package org.triplea.web.socket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.java_websocket.WebSocket;
import org.java_websocket.enums.Opcode;
import org.java_websocket.framing.CloseFrame;
import org.java_websocket.framing.Framedata;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What happens to a client that does not read what it is sent, over a real connection. The server
 * does what a test tells it to when it gets an {@link ExampleMessage}.
 */
class SlowClientTest {
  private static final int MEGABYTE = 1024 * 1024;

  private final MemoryBudget memoryBudget = new MemoryBudget(100 * MEGABYTE);
  private final AtomicInteger closedConnections = new AtomicInteger();
  private StandaloneWebsocketServer server;

  private int startServer(final Consumer<WebSocketSession> onMessage) throws IOException {
    return startServer(onMessage, ConnectionLimitsTest.LIMITS);
  }

  private int startServer(final Consumer<WebSocketSession> onMessage, final ConnectionLimits limits)
      throws IOException {
    final WebSocketMessagingBus messagingBus = new WebSocketMessagingBus();
    messagingBus.addMessageListener(
        ExampleMessage.TYPE, context -> onMessage.accept(context.getSenderSession()));
    messagingBus.addSessionDisconnectListener(
        (bus, session) -> closedConnections.incrementAndGet());
    server =
        new StandaloneWebsocketServer(
            new GenericWebSocket(messagingBus),
            new InetSocketAddress(InetAddress.getLoopbackAddress(), 0),
            limits,
            Set.of(),
            memoryBudget);
    server.startAndAwaitBind();
    return server.getPort();
  }

  @AfterEach
  void stopServer() {
    if (server != null) {
      server.shutdown();
    }
  }

  private static String readUntilClosed(final RawWebsocketClient client) throws IOException {
    Framedata frame = client.readFrame();
    while (frame.getOpcode() != Opcode.CLOSING) {
      frame = client.readFrame();
    }
    return ((CloseFrame) frame).getMessage();
  }

  @Test
  @DisplayName("Two messages of the largest size can wait for a client that reads slowly")
  void largeMessagesWait() throws Exception {
    final int port =
        startServer(
            session -> {
              session.sendText("a".repeat(16 * MEGABYTE));
              session.sendText("b".repeat(16 * MEGABYTE));
            });
    try (RawWebsocketClient client = new RawWebsocketClient(port)) {
      client.sendMessage(new ExampleMessage("request"));
      Thread.sleep(500);

      int received = 0;
      while (received < 32 * MEGABYTE) {
        final Framedata frame = client.readFrame();
        assertThat(frame.getOpcode()).isIn(Opcode.TEXT, Opcode.CONTINUOUS);
        received += frame.getPayloadData().remaining();
      }
      await().until(() -> memoryBudget.getUsedBytes() == 0);
    }
  }

  @Test
  @DisplayName("A client that is too far behind is told so, and its messages are dropped")
  void tooFarBehind() throws Exception {
    final int port =
        startServer(
            session -> {
              for (int i = 0; i < 20; i++) {
                session.sendText("x".repeat(5 * MEGABYTE));
              }
            });
    try (RawWebsocketClient client = new RawWebsocketClient(port)) {
      client.sendMessage(new ExampleMessage("request"));

      assertThat(readUntilClosed(client)).isEqualTo("Your connection is too slow for this game");
      // The server may still be busy with the request.
      await().until(() -> memoryBudget.getUsedBytes() == 0);
    }
  }

  @Test
  @DisplayName("If all clients together are too much, the one that holds the most is cut off")
  void memoryRunsOut() throws Exception {
    final int port =
        startServer(
            session -> {
              for (int i = 0; i < 6; i++) {
                session.sendText("x".repeat(5 * MEGABYTE));
              }
            });
    try (RawWebsocketClient reading = new RawWebsocketClient(port);
        RawWebsocketClient first = new RawWebsocketClient(port);
        RawWebsocketClient second = new RawWebsocketClient(port);
        RawWebsocketClient third = new RawWebsocketClient(port);
        RawWebsocketClient fourth = new RawWebsocketClient(port)) {
      first.sendMessage(new ExampleMessage("request"));
      second.sendMessage(new ExampleMessage("request"));
      third.sendMessage(new ExampleMessage("request"));
      fourth.sendMessage(new ExampleMessage("request"));

      await().until(() -> closedConnections.get() == 1);
      assertThat(memoryBudget.getUsedBytes()).isLessThan(100 * MEGABYTE);
      reading.sendFrame(Opcode.PING, true, new byte[0]);
      assertThat(reading.readFrame().getOpcode()).isEqualTo(Opcode.PONG);
    }
  }

  @Test
  @DisplayName("A message that is too much by itself costs only its recipient the connection")
  void messageRunsOutOfMemory() throws Exception {
    final MemoryBudget.Share honest =
        memoryBudget.newShare(InetAddress::getLoopbackAddress, () -> closedConnections.set(100));
    honest.setReceived(5 * MEGABYTE);
    final int port = startServer(session -> session.sendText("x".repeat(96 * MEGABYTE)));
    try (RawWebsocketClient client = new RawWebsocketClient(port)) {
      client.sendMessage(new ExampleMessage("request"));

      await().until(() -> closedConnections.get() == 1);
      assertThat(memoryBudget.getUsedBytes()).isEqualTo(5 * MEGABYTE);
    }
  }

  @Test
  @DisplayName("Closing ends within seconds, also if the client does not read what is waiting")
  void closeWithoutReading() throws Exception {
    final int port =
        startServer(
            session -> {
              session.sendText("x".repeat(16 * MEGABYTE));
              session.close();
            });
    try (RawWebsocketClient client = new RawWebsocketClient(port)) {
      client.sendMessage(new ExampleMessage("request"));

      await().atMost(Duration.ofSeconds(8)).until(() -> closedConnections.get() == 1);
      assertThat(memoryBudget.getUsedBytes()).isZero();
    }
  }

  @Test
  @DisplayName("A client that reads slowly still gets the reason for a close, before the rest")
  void closeInTheMiddleOfMessage() throws Exception {
    final int port =
        startServer(
            session -> {
              session.sendText("x".repeat(16 * MEGABYTE));
              session.close();
            });
    try (RawWebsocketClient client = new RawWebsocketClient(port)) {
      client.sendMessage(new ExampleMessage("request"));
      Thread.sleep(3000);

      assertThat(readUntilClosed(client)).isEqualTo("Session closed by server");
    }
  }

  @Test
  @DisplayName("Bad data ends a connection within seconds, also if the client does not read")
  void badDataWithoutReading() throws Exception {
    final int port = startServer(session -> session.sendText("x".repeat(16 * MEGABYTE)));
    try (RawWebsocketClient client = new RawWebsocketClient(port)) {
      client.sendMessage(new ExampleMessage("request"));
      await().until(() -> memoryBudget.getUsedBytes() > 0);
      Thread.sleep(200);

      client.sendFrame(Opcode.TEXT, true, new byte[] {(byte) 0xFF});

      await().atMost(Duration.ofSeconds(8)).until(() -> closedConnections.get() == 1);
    }
  }

  @Test
  @DisplayName("A stranger who is late is cut off, also without reading")
  void lateStrangerWithoutReading() throws Exception {
    final int port =
        startServer(
            session -> session.sendText("x".repeat(16 * MEGABYTE)),
            ConnectionLimitsTest.LIMITS.toBuilder()
                .admissionTimeout(Duration.ofSeconds(1))
                .build());
    try (RawWebsocketClient stranger = new RawWebsocketClient(port)) {
      stranger.sendMessage(new ExampleMessage("request"));

      await().atMost(Duration.ofSeconds(8)).until(() -> closedConnections.get() == 1);
    }
  }

  @Test
  @DisplayName("Replies to pings do not pile up for a client that does not read them")
  void pingsWithoutReading() throws Exception {
    final int port = startServer(session -> session.sendText("x".repeat(16 * MEGABYTE)));
    try (RawWebsocketClient client = new RawWebsocketClient(port)) {
      client.sendMessage(new ExampleMessage("request"));
      await().until(() -> memoryBudget.getUsedBytes() > 0);
      Thread.sleep(200);
      final byte[] payload = "unread".getBytes(StandardCharsets.UTF_8);

      for (int i = 0; i < 10_000; i++) {
        client.sendFrame(Opcode.PING, true, payload);
      }

      final ServerConnection connection =
          (ServerConnection) server.getConnections().iterator().next();
      await().until(() -> connection.inQueue.isEmpty());
      assertThat(connection.outQueue).hasSizeLessThan(20);
    }
  }

  @Test
  @DisplayName("A client that takes nothing at all for too long is disconnected")
  void stalledClient() {
    final WebSocket webSocket = mock(WebSocket.class);
    when(webSocket.isOpen()).thenReturn(true);
    when(webSocket.hasBufferedData()).thenReturn(true);
    final MemoryBudget.Share memory =
        memoryBudget.newShare(InetAddress::getLoopbackAddress, () -> {});
    final PacedSender sender = new PacedSender(webSocket, memory, Duration.ofMillis(300));
    final AtomicInteger gone = new AtomicInteger();

    sender.send(new OutgoingMessage("x".repeat(MEGABYTE)), gone::incrementAndGet);
    sender.send(new OutgoingMessage("more"), gone::incrementAndGet);

    verify(webSocket, timeout(5000))
        .close(CloseFrame.POLICY_VALIDATION, "Your connection was interrupted for too long");
    assertThat(gone).hasValue(2);
    assertThat(memoryBudget.getUsedBytes()).isZero();
    sender.send(new OutgoingMessage("too late"), gone::incrementAndGet);
    assertThat(gone).hasValue(3);
  }
}
