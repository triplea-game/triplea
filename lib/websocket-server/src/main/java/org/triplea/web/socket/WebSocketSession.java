package org.triplea.web.socket;

import java.net.InetAddress;
import javax.websocket.CloseReason;

public interface WebSocketSession {
  boolean isOpen();

  InetAddress getRemoteAddress();

  default void close() {
    close(new CloseReason(CloseReason.CloseCodes.NORMAL_CLOSURE, "Session closed by server"));
  }

  void close(CloseReason closeReason);

  void sendText(String text);

  /**
   * Queues a message that other sessions may send too.
   *
   * @param whenGone Called once, when the message was sent, or dropped because the session closes.
   *     That can be before this method returns.
   */
  void send(OutgoingMessage message, Runnable whenGone);

  String getId();

  /** Whether the connection has ended without either end closing it, eg: the network failed. */
  default boolean isBroken() {
    return false;
  }

  /** Lifts the limits on strangers, once the application knows who this is. */
  default void admit() {}
}
