package org.triplea.web.socket;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class StandaloneWebsocketServerTest {

  /** A game client that has the websocket setting off does this, and would wait forever. */
  @Test
  @DisplayName("A client that does not speak websocket is disconnected")
  void connectionWithoutHandshakeIsClosed() throws Exception {
    final StandaloneWebsocketServer server =
        new StandaloneWebsocketServer(new WebSocketMessagingBus(), 0);
    server.startAndAwaitBind();
    try (Socket socket = new Socket("localhost", server.getPort())) {
      socket.getOutputStream().write("not a handshake".getBytes(StandardCharsets.UTF_8));
      socket.setSoTimeout(20_000);

      final int endOfStream = -1;
      assertThat(socket.getInputStream().read()).isEqualTo(endOfStream);
    } finally {
      server.shutdown();
    }
  }
}
