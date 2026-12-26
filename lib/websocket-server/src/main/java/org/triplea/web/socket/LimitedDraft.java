package org.triplea.web.socket;

import com.google.common.base.Preconditions;
import java.nio.ByteBuffer;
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
 * Closes a connection that sends too large a message. The library's own limit is the same for all
 * connections, and does not count the middle fragments of a message until its last one arrives,
 * which may be never.
 */
class LimitedDraft extends Draft_6455 {
  /** Small fragments cost more memory than their payload, and an empty one is not free. */
  private static final int MIN_FRAGMENT_COST = 128;

  private static final int MAX_FRAME_HEADER_BYTES = 14;

  /** Null until the client has sent its handshake. */
  @Nullable private ServerConnection connection;

  private long messageBytes;

  LimitedDraft() {
    super(List.of(), StandaloneWebsocketServer.MAX_MESSAGE_BYTES);
  }

  @Override
  public Draft copyInstance() {
    return new LimitedDraft();
  }

  void setConnection(final ServerConnection connection) {
    this.connection = connection;
  }

  private int maxMessageBytes() {
    return Preconditions.checkNotNull(connection).maxMessageBytes();
  }

  /** The library calls this before it allocates memory for a frame of the announced size. */
  @Override
  public int checkAlloc(final int byteCount) throws InvalidDataException {
    if (byteCount > maxMessageBytes() + MAX_FRAME_HEADER_BYTES) {
      throw new LimitExceededException("Message is too large");
    }
    return super.checkAlloc(byteCount);
  }

  /**
   * The library fails to read some malformed frames, eg: a close frame whose reason is not UTF-8,
   * with a runtime exception. It would log that as an error and leave the connection open.
   */
  @Override
  public List<Framedata> translateFrame(final ByteBuffer received) throws InvalidDataException {
    try {
      return super.translateFrame(received);
    } catch (final RuntimeException e) {
      throw new InvalidDataException(CloseFrame.PROTOCOL_ERROR, "Malformed frame", e);
    }
  }

  @Override
  public void processFrame(final WebSocketImpl webSocket, final Framedata frame)
      throws InvalidDataException {
    if (frame instanceof DataFrame) {
      messageBytes += Math.max(MIN_FRAGMENT_COST, frame.getPayloadData().remaining());
      if (messageBytes > maxMessageBytes()) {
        throw new LimitExceededException("Message is too large");
      }
      if (frame.isFin()) {
        messageBytes = 0;
      }
    }
    super.processFrame(webSocket, frame);
  }
}
