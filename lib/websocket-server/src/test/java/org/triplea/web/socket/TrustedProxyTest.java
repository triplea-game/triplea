package org.triplea.web.socket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.google.common.net.InetAddresses;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.function.Predicate;
import org.java_websocket.framing.CloseFrame;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Whose address a server goes by when connections come through a proxy. All connections here come
 * from the loopback address, so that is the proxy. The server answers an {@link ExampleMessage}
 * with the address that it takes the sender to have.
 */
class TrustedProxyTest {
  private static final InetAddress LOOPBACK = InetAddress.getLoopbackAddress();

  private StandaloneWebsocketServer server;

  private int startServer(
      final Set<InetAddress> trustedProxies,
      final int maxStrangersPerAddress,
      final Predicate<InetAddress> banCheck)
      throws IOException {
    final WebSocketMessagingBus messagingBus = new WebSocketMessagingBus();
    messagingBus.addMessageListener(
        ExampleMessage.TYPE,
        context -> {
          final WebSocketSession session = context.getSenderSession();
          session.sendText(session.getRemoteAddress().getHostAddress());
        });
    server =
        new StandaloneWebsocketServer(
            new GenericWebSocket(messagingBus, banCheck),
            new InetSocketAddress(LOOPBACK, 0),
            ConnectionLimitsTest.LIMITS.toBuilder()
                .maxStrangersPerClient(maxStrangersPerAddress)
                .build(),
            trustedProxies);
    server.startAndAwaitBind();
    return server.getPort();
  }

  @AfterEach
  void stopServer() {
    server.shutdown();
  }

  private static RawWebsocketClient connect(final int port, final String forwardedFor)
      throws IOException {
    return new RawWebsocketClient(port, "X-Forwarded-For: " + forwardedFor + "\r\n");
  }

  private static String addressSeenByServer(final RawWebsocketClient client) throws IOException {
    client.sendMessage(new ExampleMessage("who am I?"));
    return StandardCharsets.UTF_8.decode(client.readFrame().getPayloadData()).toString();
  }

  @Test
  @DisplayName("A trusted proxy's word on the client's address is taken, for IPv4 and IPv6")
  void addressFromTrustedProxy() throws Exception {
    final int port = startServer(Set.of(LOOPBACK), 100, address -> false);
    try (RawWebsocketClient ipv4 = connect(port, "192.0.2.1");
        RawWebsocketClient ipv6 = connect(port, "2001:db8::1")) {

      assertThat(addressSeenByServer(ipv4)).isEqualTo("192.0.2.1");
      assertThat(InetAddresses.forString(addressSeenByServer(ipv6)))
          .isEqualTo(InetAddresses.forString("2001:db8::1"));
    }
  }

  /** nginx appends to the header that came with a request if it is told to pass that on. */
  @Test
  @DisplayName("Of several addresses, only the one that the proxy added counts")
  void clientCannotAddAnAddress() throws Exception {
    final int port = startServer(Set.of(LOOPBACK), 100, address -> false);
    try (RawWebsocketClient client = connect(port, "203.0.113.9, 192.0.2.1")) {

      assertThat(addressSeenByServer(client)).isEqualTo("192.0.2.1");
    }
  }

  @Test
  @DisplayName("The header is ignored from anyone who is not a trusted proxy")
  void addressFromUntrustedPeer() throws Exception {
    final int port =
        startServer(Set.of(InetAddresses.forString("192.0.2.50")), 100, address -> false);
    try (RawWebsocketClient client = connect(port, "192.0.2.1")) {

      assertThat(addressSeenByServer(client)).isEqualTo(LOOPBACK.getHostAddress());
    }
  }

  @Test
  @DisplayName("A trusted proxy that does not say who the client is gets refused")
  void proxyWithoutClientAddress() throws Exception {
    final int port = startServer(Set.of(LOOPBACK), 100, address -> false);

    assertThatThrownBy(() -> new RawWebsocketClient(port)).hasMessageContaining("refused");
    assertThatThrownBy(() -> connect(port, "unknown")).hasMessageContaining("refused");
  }

  @Test
  @DisplayName("A ban applies to the client behind the proxy, and to no other client")
  void banOfClientBehindProxy() throws Exception {
    final InetAddress banned = InetAddresses.forString("192.0.2.1");
    final int port = startServer(Set.of(LOOPBACK), 100, banned::equals);
    try (RawWebsocketClient bannedClient = connect(port, "192.0.2.1");
        RawWebsocketClient other = connect(port, "192.0.2.2")) {

      assertThat(bannedClient.readCloseCode()).isEqualTo(CloseFrame.NORMAL);
      assertThat(addressSeenByServer(other)).isEqualTo("192.0.2.2");
    }
  }

  @Test
  @DisplayName("The limit on strangers from one address counts the clients behind the proxy")
  void strangersBehindProxy() throws Exception {
    final int port = startServer(Set.of(LOOPBACK), 1, address -> false);
    final RawWebsocketClient first = connect(port, "192.0.2.1");
    try (RawWebsocketClient other = connect(port, "192.0.2.2")) {
      assertThat(addressSeenByServer(other)).isEqualTo("192.0.2.2");
      assertThatThrownBy(() -> connect(port, "192.0.2.1")).hasMessageContaining("refused");

      first.close();
      await()
          .ignoreExceptions()
          .untilAsserted(
              () -> {
                try (RawWebsocketClient next = connect(port, "192.0.2.1")) {
                  assertThat(addressSeenByServer(next)).isEqualTo("192.0.2.1");
                }
              });
    }
  }

  @Test
  @DisplayName("Connections on which a proxy has not sent a handshake yet do not block others")
  void proxyHasNoLimitBeforeTheHandshake() throws Exception {
    final int port = startServer(Set.of(LOOPBACK), 1, address -> false);
    try (Socket first = new Socket(LOOPBACK, port);
        Socket second = new Socket(LOOPBACK, port);
        RawWebsocketClient client = connect(port, "192.0.2.1")) {
      assertThat(first.isConnected() && second.isConnected()).isTrue();

      assertThat(addressSeenByServer(client)).isEqualTo("192.0.2.1");
    }
  }
}
