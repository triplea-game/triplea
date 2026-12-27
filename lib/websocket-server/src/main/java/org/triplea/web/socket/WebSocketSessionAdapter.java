package org.triplea.web.socket;

import java.io.IOException;
import java.net.InetAddress;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import javax.websocket.CloseReason;
import javax.websocket.Session;
import lombok.experimental.UtilityClass;
import org.java_websocket.WebSocket;
import org.slf4j.LoggerFactory;

/**
 * Converts 'session' objects that we receive as parameters to websocket servers to implementations
 * of the unified interface 'WebSocketSession'.
 */
@UtilityClass
public class WebSocketSessionAdapter {
  static WebSocketSession fromSession(final Session session) {
    return new WebSocketSession() {
      @Override
      public boolean isOpen() {
        return session.isOpen();
      }

      @Override
      public InetAddress getRemoteAddress() {
        return InetExtractor.extract(session.getUserProperties());
      }

      @Override
      public void close(final CloseReason closeReason) {
        try {
          session.close(closeReason);
        } catch (final IOException e) {
          LoggerFactory.getLogger(WebSocketSessionAdapter.class)
              .warn("Error closing websocket session", e);
        }
      }

      @Override
      public void sendText(final String text) {
        try {
          session.getAsyncRemote().sendText(text).get();
        } catch (final InterruptedException | ExecutionException e) {
          LoggerFactory.getLogger(WebSocketSessionAdapter.class)
              .error("Error sending websocket message", e);
        }
      }

      @Override
      public void send(final OutgoingMessage message, final Runnable whenGone) {
        sendText(message.toString());
        whenGone.run();
      }

      @Override
      public String getId() {
        return session.getId();
      }
    };
  }

  /**
   * Returns the same session for every call with the same connection, so that a session added to a
   * {@code SessionSet} on open can be removed again on close.
   */
  static synchronized WebSocketSession fromWebSocket(final WebSocket webSocket) {
    final WebSocketSession existing = webSocket.getAttachment();
    if (existing != null) {
      return existing;
    }
    final WebSocketSession session = newSession(webSocket);
    webSocket.setAttachment(session);
    return session;
  }

  private static WebSocketSession newSession(final WebSocket webSocket) {
    return new WebSocketSession() {
      private final String id = UUID.randomUUID().toString();

      private ServerConnection connection() {
        return (ServerConnection) webSocket;
      }

      @Override
      public boolean isOpen() {
        return webSocket != null && webSocket.isOpen();
      }

      @Override
      public InetAddress getRemoteAddress() {
        return webSocket.getRemoteSocketAddress().getAddress();
      }

      @Override
      public void close(final CloseReason closeReason) {
        connection()
            .getSender()
            .close(closeReason.getCloseCode().getCode(), closeReason.getReasonPhrase());
      }

      @Override
      public void sendText(final String text) {
        send(new OutgoingMessage(text), () -> {});
      }

      @Override
      public void send(final OutgoingMessage message, final Runnable whenGone) {
        connection().getSender().send(message, whenGone);
      }

      @Override
      public String getId() {
        return id;
      }

      @Override
      public boolean isBroken() {
        return connection().isBroken();
      }

      @Override
      public void admit() {
        connection().admit();
      }
    };
  }
}
