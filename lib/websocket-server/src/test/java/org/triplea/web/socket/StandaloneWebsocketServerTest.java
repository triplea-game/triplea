package org.triplea.web.socket;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.java_websocket.enums.Opcode;
import org.java_websocket.framing.CloseFrame;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class StandaloneWebsocketServerTest {
  private final StandaloneWebsocketServer server =
      new StandaloneWebsocketServer(new WebSocketMessagingBus(), 0);

  @BeforeEach
  void startServer() throws Exception {
    server.startAndAwaitBind();
  }

  @AfterEach
  void stopServer() {
    server.shutdown();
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
      final String start = "{'messageTypeId':'unused','payload':'";
      final String end = "'}";
      final String message =
          start + "x".repeat(okHttpMaxQueueSize - start.length() - end.length()) + end;
      client.sendFrame(Opcode.TEXT, true, message.getBytes(StandardCharsets.UTF_8));
      client.sendFrame(Opcode.TEXT, true, message.getBytes(StandardCharsets.UTF_8));

      client.sendFrame(Opcode.PING, true, new byte[0]);
      assertThat(client.readFrame().getOpcode()).isEqualTo(Opcode.PONG);
    }
  }
}
