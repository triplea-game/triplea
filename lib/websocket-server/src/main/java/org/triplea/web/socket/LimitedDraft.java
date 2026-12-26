package org.triplea.web.socket;

import java.nio.ByteBuffer;
import java.util.List;
import org.java_websocket.WebSocketImpl;
import org.java_websocket.drafts.Draft;
import org.java_websocket.drafts.Draft_6455;
import org.java_websocket.exceptions.InvalidDataException;
import org.java_websocket.exceptions.LimitExceededException;
import org.java_websocket.framing.CloseFrame;
import org.java_websocket.framing.DataFrame;
import org.java_websocket.framing.Framedata;

/**
 * Closes a connection that sends a message over {@link
 * StandaloneWebsocketServer#MAX_MESSAGE_BYTES}. The library's own limit rejects a large frame
 * before allocating memory for it, but does not count the middle fragments of a message until its
 * last one arrives, which may be never.
 */
class LimitedDraft extends Draft_6455 {
  /** Small fragments cost more memory than their payload, and an empty one is not free. */
  private static final int MIN_FRAGMENT_COST = 128;

  private long messageBytes;

  LimitedDraft() {
    super(List.of(), StandaloneWebsocketServer.MAX_MESSAGE_BYTES);
  }

  @Override
  public Draft copyInstance() {
    return new LimitedDraft();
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
      if (messageBytes > StandaloneWebsocketServer.MAX_MESSAGE_BYTES) {
        throw new LimitExceededException(
            "Message is too large", StandaloneWebsocketServer.MAX_MESSAGE_BYTES);
      }
      if (frame.isFin()) {
        messageBytes = 0;
      }
    }
    super.processFrame(webSocket, frame);
  }
}
