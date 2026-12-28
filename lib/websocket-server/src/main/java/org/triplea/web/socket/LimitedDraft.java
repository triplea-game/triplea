package org.triplea.web.socket;

import com.google.common.base.Preconditions;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import org.java_websocket.WebSocketImpl;
import org.java_websocket.drafts.Draft;
import org.java_websocket.drafts.Draft_6455;
import org.java_websocket.exceptions.InvalidDataException;
import org.java_websocket.exceptions.LimitExceededException;
import org.java_websocket.framing.CloseFrame;
import org.java_websocket.framing.DataFrame;
import org.java_websocket.framing.Framedata;

/**
 * Reads what one client sends, and closes the connection if a message gets too large.
 *
 * <p>Takes memory only for what has arrived, and tells the connection's {@link MemoryBudget.Share}.
 * The library would take as much as a client announces, before it sends anything. The library's own
 * limit on messages is the same for all connections, and does not count the middle fragments of a
 * message until its last one arrives, which may be never.
 */
class LimitedDraft extends Draft_6455 {
  /** Small fragments cost more memory than their payload, and an empty one is not free. */
  private static final int MIN_FRAGMENT_COST = 128;

  private static final int INITIAL_FRAME_BUFFER_BYTES = 1024;

  /**
   * Handling a message takes many times its size, until it is passed on. Large ones wait for each
   * other, so that this memory is needed only once.
   */
  private static final int LARGE_MESSAGE_BYTES = 256 * 1024;

  private final Object largeMessageLock;

  /** Null until the client has sent its handshake. */
  @Nullable private ServerConnection connection;

  /** What has arrived of the current frame; null between frames. */
  @Nullable private ByteBuffer arriving;

  /** Size of the current message's earlier frames, which the library holds on to. */
  private long messageBytes;

  LimitedDraft(final Object largeMessageLock) {
    super(List.of(), StandaloneWebsocketServer.MAX_MESSAGE_BYTES);
    this.largeMessageLock = largeMessageLock;
  }

  @Override
  public Draft copyInstance() {
    return new LimitedDraft(largeMessageLock);
  }

  void setConnection(final ServerConnection connection) {
    this.connection = connection;
  }

  private ServerConnection connection() {
    return Preconditions.checkNotNull(connection);
  }

  @Override
  public List<Framedata> translateFrame(final ByteBuffer received) throws InvalidDataException {
    final List<Framedata> frames = new ArrayList<>();
    while (received.hasRemaining()) {
      arriving = addToFrame(received, arriving);
      if (missingBytes(arriving) == 0) {
        frames.addAll(readFrame(arriving.flip()));
        arriving = null;
      }
    }
    reportMemory();
    return frames;
  }

  /** Moves bytes to the buffer until the frame is complete, and returns a larger one if needed. */
  private ByteBuffer addToFrame(final ByteBuffer received, @Nullable final ByteBuffer frame)
      throws LimitExceededException {
    ByteBuffer buffer = frame == null ? ByteBuffer.allocate(INITIAL_FRAME_BUFFER_BYTES) : frame;
    for (int missing = missingBytes(buffer);
        missing > 0 && received.hasRemaining();
        missing = missingBytes(buffer)) {
      final int count = Math.min(missing, received.remaining());
      if (buffer.remaining() < count) {
        final int enough = Math.max(buffer.position() + count, 2 * buffer.capacity());
        final int all = buffer.position() + missing;
        buffer = ByteBuffer.allocate(Math.min(enough, all)).put(buffer.flip());
      }
      buffer.put(received.slice(received.position(), count));
      received.position(received.position() + count);
    }
    return buffer;
  }

  /**
   * Returns how many more bytes the frame needs, as far as that is known: the length of the payload
   * is part of the header.
   */
  private int missingBytes(final ByteBuffer buffer) throws LimitExceededException {
    final int arrived = buffer.position();
    if (arrived < 2) {
      return 2 - arrived;
    }
    final boolean masked = (buffer.get(1) & 0x80) != 0;
    final int shortLength = buffer.get(1) & 0x7F;
    final int extendedLengthBytes = shortLength == 127 ? 8 : shortLength == 126 ? 2 : 0;
    final int headerBytes = 2 + extendedLengthBytes + (masked ? 4 : 0);
    if (arrived < headerBytes) {
      return headerBytes - arrived;
    }
    final long payloadBytes =
        switch (extendedLengthBytes) {
          case 8 -> buffer.getLong(2);
          case 2 -> Short.toUnsignedInt(buffer.getShort(2));
          default -> shortLength;
        };
    if (payloadBytes < 0 || payloadBytes > connection().maxMessageBytes()) {
      throw new LimitExceededException("Message is too large");
    }
    return headerBytes + (int) payloadBytes - arrived;
  }

  /**
   * The library fails to read some malformed frames, eg: a close frame whose reason is not UTF-8,
   * with a runtime exception. It would log that as an error and leave the connection open.
   */
  private List<Framedata> readFrame(final ByteBuffer wholeFrame) throws InvalidDataException {
    try {
      return super.translateFrame(wholeFrame);
    } catch (final RuntimeException e) {
      throw new InvalidDataException(CloseFrame.PROTOCOL_ERROR, "Malformed frame", e);
    }
  }

  @Override
  public void processFrame(final WebSocketImpl webSocket, final Framedata frame)
      throws InvalidDataException {
    if (!(frame instanceof DataFrame)) {
      super.processFrame(webSocket, frame);
      return;
    }
    messageBytes += Math.max(MIN_FRAGMENT_COST, frame.getPayloadData().remaining());
    if (messageBytes > connection().maxMessageBytes()) {
      throw new LimitExceededException("Message is too large");
    }
    reportMemory();
    if (!frame.isFin()) {
      super.processFrame(webSocket, frame);
      return;
    }
    if (messageBytes > LARGE_MESSAGE_BYTES) {
      synchronized (largeMessageLock) {
        super.processFrame(webSocket, frame);
      }
    } else {
      super.processFrame(webSocket, frame);
    }
    messageBytes = 0;
    reportMemory();
  }

  private void reportMemory() {
    connection()
        .getMemory()
        .setReceived((arriving == null ? 0 : arriving.capacity()) + messageBytes);
  }
}
