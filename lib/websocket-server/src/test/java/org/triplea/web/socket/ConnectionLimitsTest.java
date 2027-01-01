package org.triplea.web.socket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.google.common.net.InetAddresses;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.java_websocket.WebSocketAdapter;
import org.java_websocket.drafts.Draft;
import org.java_websocket.enums.Opcode;
import org.java_websocket.framing.CloseFrame;
import org.java_websocket.framing.Framedata;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What a server does with strangers, over real connections. An {@link ExampleMessage} makes the
 * server admit its sender.
 */
class ConnectionLimitsTest {
  /** Enough for all that is not the subject of a test. */
  static final ConnectionLimits LIMITS =
      ConnectionLimits.builder()
          .maxConnections(100)
          .maxConnectionsPerClient(100)
          .maxStrangers(100)
          .maxStrangersPerClient(100)
          .maxStrangerMessageBytes(1000)
          .admissionTimeout(Duration.ofMinutes(1))
          .build();

  private StandaloneWebsocketServer server;

  private int startServer(final ConnectionLimits limits) throws IOException {
    final WebSocketMessagingBus messagingBus = new WebSocketMessagingBus();
    messagingBus.addMessageListener(
        ExampleMessage.TYPE,
        context -> {
          context.getSenderSession().admit();
          context.getSenderSession().sendText("admitted");
        });
    server =
        new StandaloneWebsocketServer(
            new GenericWebSocket(messagingBus),
            new InetSocketAddress(InetAddress.getLoopbackAddress(), 0),
            limits,
            Set.of());
    server.startAndAwaitBind();
    return server.getPort();
  }

  @AfterEach
  void stopServer() {
    if (server != null) {
      server.shutdown();
    }
  }

  private static RawWebsocketClient admittedClient(final int port) throws IOException {
    final RawWebsocketClient client = new RawWebsocketClient(port);
    client.sendMessage(new ExampleMessage("admit me"));
    assertThat(client.readFrame().getOpcode()).isEqualTo(Opcode.TEXT);
    return client;
  }

  private static void assertIsOpen(final RawWebsocketClient client) throws IOException {
    client.sendFrame(Opcode.PING, true, new byte[0]);
    assertThat(client.readFrame().getOpcode()).isEqualTo(Opcode.PONG);
  }

  @Test
  @DisplayName("A connection over the total is refused, until another one closes")
  void totalConnections() throws Exception {
    final int port = startServer(LIMITS.toBuilder().maxConnections(2).build());
    final RawWebsocketClient first = admittedClient(port);
    try (RawWebsocketClient second = admittedClient(port)) {
      assertThatThrownBy(() -> new RawWebsocketClient(port)).isInstanceOf(IOException.class);

      first.close();
      await().ignoreExceptions().untilAsserted(() -> admittedClient(port).close());
      second.sendFrame(Opcode.PING, true, new byte[0]);
      assertThat(second.readFrame().getOpcode()).isEqualTo(Opcode.PONG);
    }
  }

  @Test
  @DisplayName("One address can have few strangers at a time, but any number of admitted ones")
  void strangersPerAddress() throws Exception {
    final int port = startServer(LIMITS.toBuilder().maxStrangersPerClient(1).build());
    try (RawWebsocketClient firstAdmitted = admittedClient(port);
        RawWebsocketClient secondAdmitted = admittedClient(port);
        RawWebsocketClient stranger = new RawWebsocketClient(port)) {

      assertThatThrownBy(() -> new RawWebsocketClient(port)).isInstanceOf(IOException.class);

      for (final RawWebsocketClient client : List.of(firstAdmitted, secondAdmitted, stranger)) {
        client.sendFrame(Opcode.PING, true, new byte[0]);
        assertThat(client.readFrame().getOpcode()).isEqualTo(Opcode.PONG);
      }
    }
  }

  @Test
  @DisplayName("When there are too many strangers, the oldest one makes room for the next")
  void oldestStrangerMakesRoom() throws Exception {
    final int port = startServer(LIMITS.toBuilder().maxStrangers(2).build());
    try (RawWebsocketClient member = admittedClient(port);
        RawWebsocketClient first = new RawWebsocketClient(port);
        RawWebsocketClient second = new RawWebsocketClient(port);
        RawWebsocketClient third = new RawWebsocketClient(port)) {

      assertThatThrownBy(first::readFrame).isInstanceOf(IOException.class);
      assertIsOpen(second);
      assertIsOpen(third);
      assertIsOpen(member);
    }
  }

  @Test
  @DisplayName("When all connections are taken, a stranger makes room, but nobody who is admitted")
  void onlyStrangersMakeRoom() throws Exception {
    final int port = startServer(LIMITS.toBuilder().maxConnections(3).build());
    try (RawWebsocketClient member = admittedClient(port);
        RawWebsocketClient stranger = new RawWebsocketClient(port);
        RawWebsocketClient secondMember = admittedClient(port);
        RawWebsocketClient thirdMember = admittedClient(port)) {

      assertThatThrownBy(stranger::readFrame).isInstanceOf(IOException.class);
      assertThatThrownBy(() -> new RawWebsocketClient(port)).isInstanceOf(IOException.class);
      assertIsOpen(member);
      assertIsOpen(secondMember);
      assertIsOpen(thirdMember);
    }
  }

  private static ServerConnection connectionFrom(final String address) {
    final Socket peer = mock(Socket.class);
    when(peer.getInetAddress()).thenReturn(InetAddresses.forString(address));
    final ServerConnection connection =
        new ServerConnection(
            mock(WebSocketAdapter.class),
            List.<Draft>of(),
            LIMITS,
            new MemoryBudget(1000),
            closed -> {});
    connection.setPeer(peer);
    return connection;
  }

  private static boolean hasTooMany(
      final String address,
      final List<ServerConnection> connections,
      final ConnectionLimits limits) {
    return ConnectionAcceptor.hasTooMany(InetAddresses.forString(address), connections, limits);
  }

  @Test
  @DisplayName("One client can have few connections, admitted ones included, in all of its /64")
  void connectionsPerClient() {
    final ConnectionLimits two = LIMITS.toBuilder().maxConnectionsPerClient(2).build();
    final ServerConnection admitted = connectionFrom("2001:db8::1");
    admitted.admit();
    final ServerConnection stranger = connectionFrom("2001:db8::2:2");

    assertThat(hasTooMany("2001:db8::3:3:3", List.of(admitted), two)).isFalse();
    assertThat(hasTooMany("2001:db8::3:3:3", List.of(admitted, stranger), two)).isTrue();
    assertThat(hasTooMany("2001:db8:0:1::1", List.of(admitted, stranger), two)).isFalse();
  }

  @Test
  @DisplayName("Strangers count per IPv6 /64 too")
  void strangersPerNetwork() {
    final ConnectionLimits one = LIMITS.toBuilder().maxStrangersPerClient(1).build();
    final ServerConnection stranger = connectionFrom("2001:db8::1");

    assertThat(hasTooMany("2001:db8::2", List.of(stranger), one)).isTrue();
    assertThat(hasTooMany("2001:db8:0:1::1", List.of(stranger), one)).isFalse();

    stranger.admit();
    assertThat(hasTooMany("2001:db8::2", List.of(stranger), one)).isFalse();
  }

  @Test
  @DisplayName("A connection that has not sent a handshake counts too")
  void silentConnectionIsStranger() throws Exception {
    final int port = startServer(LIMITS.toBuilder().maxStrangersPerClient(1).build());
    try (Socket silent = new Socket("localhost", port)) {
      assertThat(silent.isConnected()).isTrue();

      assertThatThrownBy(() -> new RawWebsocketClient(port)).isInstanceOf(IOException.class);
    }
  }

  @Test
  @DisplayName("A stranger who is not admitted in time is disconnected; an admitted one is not")
  void admissionTimeout() throws Exception {
    final int port =
        startServer(LIMITS.toBuilder().admissionTimeout(Duration.ofSeconds(1)).build());
    try (RawWebsocketClient admitted = admittedClient(port);
        RawWebsocketClient stranger = new RawWebsocketClient(port)) {

      assertThat(stranger.readCloseCode()).isEqualTo(CloseFrame.POLICY_VALIDATION);
      admitted.sendFrame(Opcode.PING, true, new byte[0]);
      assertThat(admitted.readFrame().getOpcode()).isEqualTo(Opcode.PONG);
    }
  }

  @Test
  @DisplayName("Announcing a large message closes a stranger's connection before the data arrives")
  void strangerMessageSize() throws Exception {
    final int port = startServer(LIMITS);
    try (RawWebsocketClient stranger = new RawWebsocketClient(port)) {
      stranger.sendFrameHeader(Opcode.TEXT, true, 1100);

      assertThat(stranger.readCloseCode()).isEqualTo(CloseFrame.TOOBIG);
    }
  }

  @Test
  @DisplayName("A stranger's fragments are added up")
  void strangerFragments() throws Exception {
    final int port = startServer(LIMITS);
    try (RawWebsocketClient stranger = new RawWebsocketClient(port)) {
      stranger.sendFrame(Opcode.TEXT, false, new byte[600]);
      stranger.sendFrame(Opcode.CONTINUOUS, false, new byte[600]);

      assertThat(stranger.readCloseCode()).isEqualTo(CloseFrame.TOOBIG);
    }
  }

  @Test
  @DisplayName("Once admitted, a connection may send large messages")
  void admittedMessageSize() throws Exception {
    final int port = startServer(LIMITS);
    try (RawWebsocketClient admitted = admittedClient(port)) {
      admitted.sendFrame(
          Opcode.BINARY, true, new byte[StandaloneWebsocketServer.MAX_MESSAGE_BYTES]);

      admitted.sendFrame(Opcode.PING, true, new byte[0]);
      final Framedata reply = admitted.readFrame();
      assertThat(reply.getOpcode()).isEqualTo(Opcode.PONG);
    }
  }

  @Test
  @DisplayName("A handshake that goes on and on is cut off")
  void endlessHandshake() throws Exception {
    final int port = startServer(LIMITS);
    try (Socket socket = new Socket("localhost", port)) {
      // Well before the five seconds that a handshake may take.
      socket.setSoTimeout(3000);
      final byte[] header = ("X: " + "x".repeat(1000) + "\r\n").getBytes(StandardCharsets.UTF_8);
      socket.getOutputStream().write("GET / HTTP/1.1\r\n".getBytes(StandardCharsets.UTF_8));

      assertThatThrownBy(
              () -> {
                for (int i = 0; i < 1000; i++) {
                  socket.getOutputStream().write(header);
                }
                socket.getInputStream().readAllBytes();
                throw new EOFException();
              })
          .isInstanceOf(IOException.class)
          .isNotInstanceOf(SocketTimeoutException.class);
    }
  }
}
