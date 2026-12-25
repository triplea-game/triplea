package org.triplea.http.client.web.socket;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class NoDelaySocketFactoryTest {
  @Test
  @DisplayName("Our connections send small messages without delay")
  void connectionsHaveNoDelay() throws IOException {
    try (Socket socket = WebSocketConnection.defaultHttpClient().socketFactory().createSocket()) {
      assertThat(socket.getTcpNoDelay()).isTrue();
    }
  }

  @Test
  @DisplayName("However a socket is made, it has no delay")
  void allSocketsHaveNoDelay() throws IOException {
    final NoDelaySocketFactory factory = new NoDelaySocketFactory();
    final InetAddress localhost = InetAddress.getLoopbackAddress();
    try (ServerSocket server = new ServerSocket(0, 10, localhost)) {
      final String name = localhost.getHostAddress();
      final int port = server.getLocalPort();
      try (Socket byName = factory.createSocket(name, port);
          Socket byNameFromAddress = factory.createSocket(name, port, localhost, 0);
          Socket byAddress = factory.createSocket(localhost, port);
          Socket byAddressFromAddress = factory.createSocket(localhost, port, localhost, 0)) {

        assertThat(byName.getTcpNoDelay()).isTrue();
        assertThat(byNameFromAddress.getTcpNoDelay()).isTrue();
        assertThat(byAddress.getTcpNoDelay()).isTrue();
        assertThat(byAddressFromAddress.getTcpNoDelay()).isTrue();
      }
    }
  }
}
