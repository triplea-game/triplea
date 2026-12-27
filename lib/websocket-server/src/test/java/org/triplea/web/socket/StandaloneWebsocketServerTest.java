package org.triplea.web.socket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.google.gson.Gson;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.StandardSocketOptions;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.java_websocket.WebSocketImpl;
import org.java_websocket.enums.Opcode;
import org.java_websocket.framing.CloseFrame;
import org.java_websocket.framing.Framedata;
import org.java_websocket.framing.PingFrame;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.triplea.http.client.web.socket.GenericWebSocketClient;

class StandaloneWebsocketServerTest {
  private final WebSocketMessagingBus messagingBus = new WebSocketMessagingBus();
  private final StandaloneWebsocketServer server =
      new StandaloneWebsocketServer(
          new GenericWebSocket(messagingBus),
          new InetSocketAddress(0),
          ConnectionLimitsTest.LIMITS.toBuilder()
              .maxStrangerMessageBytes(StandaloneWebsocketServer.MAX_MESSAGE_BYTES)
              .build(),
          Set.of());

  @BeforeEach
  void startServer() throws Exception {
    server.startAndAwaitBind();
  }

  @AfterEach
  void stopServer() {
    server.shutdown();
  }

  @Test
  @DisplayName("Small messages are sent without waiting for the client to confirm the last one")
  void noDelay() throws Exception {
    try (RawWebsocketClient client = new RawWebsocketClient(server.getPort())) {
      client.sendFrame(Opcode.PING, true, new byte[0]);
      assertThat(client.readFrame().getOpcode()).isEqualTo(Opcode.PONG);

      final WebSocketImpl connection = (WebSocketImpl) server.getConnections().iterator().next();
      final SocketChannel channel = (SocketChannel) connection.getSelectionKey().channel();
      assertThat(channel.getOption(StandardSocketOptions.TCP_NODELAY)).isTrue();
    }
  }

  /** Now and then, the library loses the signal that there is something to send. */
  @Test
  @DisplayName("What waits to be sent is sent, even if the library has not noticed it")
  void missedWrite() throws Exception {
    try (RawWebsocketClient client = new RawWebsocketClient(server.getPort())) {
      client.sendFrame(Opcode.PING, true, new byte[0]);
      assertThat(client.readFrame().getOpcode()).isEqualTo(Opcode.PONG);
      final WebSocketImpl connection = (WebSocketImpl) server.getConnections().iterator().next();

      final byte[] emptyTextFrame = {(byte) 0x81, 0};
      connection.outQueue.add(ByteBuffer.wrap(emptyTextFrame));

      assertThat(client.readFrame().getOpcode()).isEqualTo(Opcode.TEXT);
    }
  }

  /** A game client that has the websocket setting off does this, and would wait forever. */
  @Test
  @DisplayName("A client that does not speak websocket is disconnected")
  void connectionWithoutHandshakeIsClosed() throws Exception {
    try (Socket socket = new Socket("localhost", server.getPort())) {
      socket.getOutputStream().write("not a handshake".getBytes(StandardCharsets.UTF_8));
      socket.setSoTimeout(20_000);

      final int endOfStream = -1;
      assertThat(socket.getInputStream().read()).isEqualTo(endOfStream);
    }
  }

  /** Eg: the network of a player goes down. Nothing says so, but pings stay without an answer. */
  @Test
  @DisplayName("A client that has gone silent counts as disconnected")
  void silentClientIsRemoved() throws Exception {
    final CountDownLatch disconnected = new CountDownLatch(1);
    messagingBus.addSessionDisconnectListener((bus, session) -> disconnected.countDown());
    server.setConnectionLostTimeout(1);

    try (RawWebsocketClient ignored = new RawWebsocketClient(server.getPort())) {
      assertThat(disconnected.await(10, TimeUnit.SECONDS)).isTrue();
    }
  }

  /**
   * The library replies before it notes that the client closed, and can be overtaken by the end.
   */
  @Test
  @DisplayName("A client that closes the connection has left, even if it is gone at once")
  void closedConnectionIsNotBroken() throws Exception {
    try (RawWebsocketClient client = new RawWebsocketClient(server.getPort())) {
      client.sendFrame(Opcode.PING, true, new byte[0]);
      assertThat(client.readFrame().getOpcode()).isEqualTo(Opcode.PONG);
      final ServerConnection connection =
          (ServerConnection) server.getConnections().iterator().next();

      connection.close(CloseFrame.NORMAL, "", true);
      connection.closeConnection(CloseFrame.ABNORMAL_CLOSE, "", true);

      assertThat(connection.isBroken()).isFalse();
    }
  }

  @Test
  @DisplayName("Announcing a huge frame closes that connection and no other")
  void hugeFrameClosesOnlyItsOwnConnection() throws Exception {
    try (RawWebsocketClient attacker = new RawWebsocketClient(server.getPort());
        RawWebsocketClient bystander = new RawWebsocketClient(server.getPort())) {
      attacker.sendFrameHeader(Opcode.TEXT, true, Integer.MAX_VALUE - 100);

      assertThat(attacker.readCloseCode()).isEqualTo(CloseFrame.TOOBIG);
      bystander.sendFrame(Opcode.PING, true, new byte[0]);
      assertThat(bystander.readFrame().getOpcode()).isEqualTo(Opcode.PONG);
    }
  }

  /**
   * A player who hosts sees each warning and error as a dialog, so a stranger must not cause any.
   */
  @Test
  @DisplayName("Bad data from a client is logged below 'warn'")
  void badDataIsNoWarning() throws Exception {
    final Logger logger = (Logger) LoggerFactory.getLogger("org.triplea.web.socket");
    final Logger messagingBusLogger = (Logger) LoggerFactory.getLogger(WebSocketMessagingBus.class);
    final Logger websocketLogger = (Logger) LoggerFactory.getLogger(GenericWebSocket.class);
    final Level messagingBusLevel = messagingBusLogger.getLevel();
    final Level websocketLevel = websocketLogger.getLevel();
    final ListAppender<ILoggingEvent> logged = new ListAppender<>();
    logged.start();
    logger.addAppender(logged);
    messagingBusLogger.setLevel(Level.INFO);
    websocketLogger.setLevel(Level.INFO);
    try (RawWebsocketClient hugeFrame = new RawWebsocketClient(server.getPort());
        RawWebsocketClient notStarted = new RawWebsocketClient(server.getPort());
        RawWebsocketClient notUtf8 = new RawWebsocketClient(server.getPort());
        RawWebsocketClient badReason = new RawWebsocketClient(server.getPort());
        RawWebsocketClient notJson = new RawWebsocketClient(server.getPort())) {
      hugeFrame.sendFrameHeader(Opcode.TEXT, true, 1L << 40);
      notStarted.sendFrame(Opcode.CONTINUOUS, false, new byte[1]);
      notUtf8.sendFrame(Opcode.TEXT, true, new byte[] {(byte) 0xFF});
      badReason.sendFrame(Opcode.CLOSING, true, new byte[] {0x03, (byte) 0xE8, (byte) 0xFF});
      notJson.sendFrame(Opcode.TEXT, true, new byte[] {'x'});

      assertThat(hugeFrame.readCloseCode()).isEqualTo(CloseFrame.TOOBIG);
      assertThat(notStarted.readCloseCode()).isEqualTo(CloseFrame.PROTOCOL_ERROR);
      assertThat(notUtf8.readCloseCode()).isEqualTo(CloseFrame.NO_UTF8);
      assertThat(badReason.readCloseCode()).isEqualTo(CloseFrame.PROTOCOL_ERROR);
      assertThat(notJson.readFrame().getOpcode()).isEqualTo(Opcode.TEXT);
      assertThat(logged.list).hasSize(5).allMatch(event -> event.getLevel() == Level.INFO);
    } finally {
      logger.detachAppender(logged);
      messagingBusLogger.setLevel(messagingBusLevel);
      websocketLogger.setLevel(websocketLevel);
    }
  }

  @Test
  @DisplayName("Fragments that add up to too large a message close the connection")
  void endlessFragmentsCloseTheConnection() throws Exception {
    try (RawWebsocketClient client = new RawWebsocketClient(server.getPort())) {
      final byte[] quarterOfLimit = new byte[StandaloneWebsocketServer.MAX_MESSAGE_BYTES / 4];
      client.sendFrame(Opcode.TEXT, false, quarterOfLimit);
      client.sendFrame(Opcode.CONTINUOUS, false, quarterOfLimit);
      client.sendFrame(Opcode.CONTINUOUS, false, quarterOfLimit);
      client.sendFrame(Opcode.CONTINUOUS, false, quarterOfLimit);
      client.sendFrame(Opcode.CONTINUOUS, false, new byte[1]);

      assertThat(client.readCloseCode()).isEqualTo(CloseFrame.TOOBIG);
    }
  }

  @Test
  @DisplayName("The largest message that OkHttp can send is accepted, more than once")
  void largestClientMessageIsAccepted() throws Exception {
    try (RawWebsocketClient client = new RawWebsocketClient(server.getPort())) {
      final int okHttpMaxQueueSize = 16 * 1024 * 1024;
      final String start = "{\"messageTypeId\":\"unused\",\"payload\":\"";
      final String end = "\"}";
      final String message =
          start + "x".repeat(okHttpMaxQueueSize - start.length() - end.length()) + end;
      client.sendFrame(Opcode.TEXT, true, message.getBytes(StandardCharsets.UTF_8));
      client.sendFrame(Opcode.TEXT, true, message.getBytes(StandardCharsets.UTF_8));

      client.sendFrame(Opcode.PING, true, new byte[0]);
      assertThat(client.readFrame().getOpcode()).isEqualTo(Opcode.PONG);
    }
  }

  /** A client drops the connection if the reply to its ping is late, eg: on a slow network. */
  @Test
  @DisplayName("Little of a large message is queued ahead of the reply to a ping")
  void pingIsAnsweredDuringLargeMessage() throws Exception {
    messagingBus.addMessageListener(
        ExampleMessage.TYPE,
        context -> context.getSenderSession().sendText("x".repeat(16 * 1024 * 1024)));
    try (RawWebsocketClient client = new RawWebsocketClient(server.getPort())) {
      client.sendMessage(new ExampleMessage("request"));
      client.readFrame();
      // While nothing is read, the server queues all that it is going to queue ahead of the reply.
      Thread.sleep(300);
      client.sendFrame(Opcode.PING, true, new byte[0]);

      int bytesBeforeReply = 0;
      Framedata frame = client.readFrame();
      while (frame.getOpcode() != Opcode.PONG) {
        bytesBeforeReply += frame.getPayloadData().remaining();
        frame = client.readFrame();
      }
      assertThat(bytesBeforeReply).isLessThan(1_500_000);
    }
  }

  @Test
  @DisplayName("A ping that arrives as the connection closes is no error")
  void pingOnClosedConnection() throws Exception {
    try (RawWebsocketClient client = new RawWebsocketClient(server.getPort())) {
      client.sendFrame(Opcode.PING, true, new byte[0]);
      assertThat(client.readFrame().getOpcode()).isEqualTo(Opcode.PONG);
      final WebSocketImpl connection = (WebSocketImpl) server.getConnections().iterator().next();
      connection.closeConnection(CloseFrame.NORMAL, "Closed by the test");

      assertThatCode(() -> server.onWebsocketPing(connection, new PingFrame()))
          .doesNotThrowAnyException();
    }
  }

  @Test
  @DisplayName("Large and small messages arrive intact and in the order they were sent")
  void messagesArriveIntactAndInOrder() {
    // Repeats every 3 characters, so that some fragments end between the two halves of an emoji.
    final String large = "\uD83D\uDE00\u00E9".repeat(500_000);
    messagingBus.addMessageListener(
        ExampleMessage.TYPE,
        context -> {
          final WebSocketSession session = context.getSenderSession();
          for (final String text : List.of("first", large, "", "last")) {
            session.sendText(new Gson().toJson(new ExampleMessage(text).toEnvelope()));
          }
        });
    final List<String> received = new CopyOnWriteArrayList<>();
    final GenericWebSocketClient client =
        new GenericWebSocketClient(URI.create("ws://localhost:" + server.getPort()), Map.of());
    client.addListener(ExampleMessage.TYPE, message -> received.add(message.getMessageData()));
    client.connect();
    try {
      client.sendMessage(new ExampleMessage("request"));

      await().until(() -> received.size() >= 4);
      assertThat(received).containsExactly("first", large, "", "last");
    } finally {
      client.shutdown();
    }
  }

  @Test
  @DisplayName("Closing a session first sends the messages that are waiting")
  void closeSendsWaitingMessagesFirst() throws Exception {
    messagingBus.addMessageListener(
        ExampleMessage.TYPE,
        context -> {
          context.getSenderSession().sendText("x".repeat(16 * 1024 * 1024));
          context.getSenderSession().sendText("last");
          context.getSenderSession().close();
        });
    try (RawWebsocketClient client = new RawWebsocketClient(server.getPort())) {
      client.sendMessage(new ExampleMessage("request"));

      boolean lastArrived = false;
      Framedata frame = client.readFrame();
      while (frame.getOpcode() != Opcode.CLOSING) {
        lastArrived |= frame.getPayloadData().equals(StandardCharsets.UTF_8.encode("last"));
        frame = client.readFrame();
      }
      assertThat(lastArrived).isTrue();
    }
  }

  @Test
  @DisplayName("A client that is busy sending a message is not taken for dead")
  void connectionStaysOpenWhileReceivingSlowMessage() throws Exception {
    server.setConnectionLostTimeout(1);
    try (RawWebsocketClient client = new RawWebsocketClient(server.getPort())) {
      // Without answering the server's pings, for longer than the 1.5 seconds it allows.
      final int payloadLength = 25;
      client.sendFrameHeader(Opcode.BINARY, true, payloadLength);
      for (int i = 0; i < payloadLength; i++) {
        Thread.sleep(100);
        client.sendPayloadByte();
      }

      client.sendFrame(Opcode.PING, true, new byte[0]);
      Framedata frame = client.readFrame();
      while (frame.getOpcode() == Opcode.PING) {
        frame = client.readFrame();
      }
      assertThat(frame.getOpcode()).isEqualTo(Opcode.PONG);
    }
  }

  @Test
  @DisplayName("Who waits for the end of the server hears of it")
  void awaitEnd() {
    server.shutdown();

    assertTimeoutPreemptively(Duration.ofSeconds(10), server::awaitEnd);
  }
}
