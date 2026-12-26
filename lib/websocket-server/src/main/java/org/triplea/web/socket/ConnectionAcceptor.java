package org.triplea.web.socket;

import java.io.IOException;
import java.net.StandardSocketOptions;
import java.nio.channels.SelectionKey;
import java.nio.channels.SocketChannel;
import java.time.Duration;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.java_websocket.WebSocketAdapter;
import org.java_websocket.WebSocketImpl;
import org.java_websocket.drafts.Draft;
import org.java_websocket.enums.ReadyState;
import org.java_websocket.framing.CloseFrame;
import org.java_websocket.server.DefaultWebSocketServerFactory;
import org.triplea.java.Interruptibles;

/**
 * Closes connections that do not become websockets soon after they open. The library lets them wait
 * forever, which a client that speaks another protocol does too.
 */
@Slf4j
class ConnectionAcceptor extends DefaultWebSocketServerFactory {
  private static final Duration HANDSHAKE_TIMEOUT = Duration.ofSeconds(5);
  private static final int SEND_BUFFER_BYTES = 256 * 1024;

  @Override
  public WebSocketImpl createWebSocket(final WebSocketAdapter adapter, final List<Draft> drafts) {
    final ServerConnection connection = new ServerConnection(adapter, drafts);
    Thread.startVirtualThread(
        () -> {
          Interruptibles.sleep(HANDSHAKE_TIMEOUT.toMillis());
          if (connection.getReadyState() == ReadyState.NOT_YET_CONNECTED) {
            connection.closeConnection(CloseFrame.PROTOCOL_ERROR, "No websocket handshake");
          }
        });
    return connection;
  }

  /** Left alone, the system may grow the buffer until a pong waits a minute behind its data. */
  @Override
  public SocketChannel wrapChannel(final SocketChannel channel, final SelectionKey key) {
    try {
      channel.setOption(StandardSocketOptions.SO_SNDBUF, SEND_BUFFER_BYTES);
    } catch (final IOException e) {
      log.debug("Connection closed as soon as it opened", e);
    }
    return channel;
  }
}
