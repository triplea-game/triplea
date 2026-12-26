package org.triplea.game.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.google.gson.Gson;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.triplea.game.server.relay.GameRelayEnvelope;
import org.triplea.game.server.relay.RelayControl.JoinPayload;
import org.triplea.http.client.lobby.game.relay.Ed25519;
import org.triplea.http.client.web.socket.GenericWebSocketClient;

/**
 * Runs a relay as its own process, as on a server, with a {@link FakeLobby} and with players who
 * come through a proxy. Only another process can be sent the signals that stop a relay.
 */
class RelayServerMainTest {
  private static final Gson GSON = new Gson();

  private final KeyPair lobbyKeys = Ed25519.generateKeyPair();
  @TempDir private Path tempDir;
  private FakeLobby lobby;
  private int relayPort;
  private Process relay;

  @BeforeEach
  void startLobbyAndRelay() throws IOException {
    lobby = new FakeLobby(0, "the secret");
    relayPort = FakeLobby.findFreePort();
    final ProcessBuilder builder =
        new ProcessBuilder(
            Path.of(System.getProperty("java.home"), "bin", "java").toString(),
            "-Xmx200m",
            "-Dlogback.configurationFile=" + Path.of("logback.xml").toAbsolutePath(),
            "-cp",
            System.getProperty("java.class.path"),
            RelayServerMain.class.getName());
    builder
        .environment()
        .putAll(
            Map.of(
                "TRIPLEA_RELAY_LOBBY_PUBLIC_KEYS",
                Ed25519.toText(lobbyKeys.getPublic()),
                "TRIPLEA_RELAY_LOBBY_URI",
                "http://localhost:" + lobby.port(),
                "TRIPLEA_RELAY_PUBLIC_URI",
                "wss://relay.example.org/relay",
                "TRIPLEA_RELAY_SECRET",
                "the secret",
                "TRIPLEA_RELAY_PORT",
                String.valueOf(relayPort),
                "TRIPLEA_RELAY_BIND_ADDRESS",
                "127.0.0.1"));
    relay =
        builder
            .redirectErrorStream(true)
            .redirectOutput(tempDir.resolve("relay.log").toFile())
            .start();
    await().until(() -> !lobby.acceptedKeepAlives.isEmpty());
  }

  @AfterEach
  void stopAll() throws IOException, InterruptedException {
    relay.destroyForcibly();
    lobby.close();
    // Shown only if the test failed.
    System.out.println(Files.readString(tempDir.resolve("relay.log")));
  }

  /**
   * When 'relay.sh' in the infrastructure repository updates a server, it starts a new relay, and
   * stops the old one once the new one's log has this line. Change both together.
   */
  @Test
  @DisplayName("The log says in the agreed words that the lobby has accepted the relay")
  void logsRegistration() {
    await()
        .untilAsserted(
            () ->
                assertThat(Files.readString(tempDir.resolve("relay.log")))
                    .contains("Registered with the lobby"));
  }

  @Test
  @DisplayName("Given the lobby's keys, the relay lets in nobody without a pass from the lobby")
  void passIsNeeded() {
    final GenericWebSocketClient stranger =
        GenericWebSocketClient.builder()
            .websocketUri(URI.create("ws://localhost:" + relayPort))
            .errorHandler(error -> {})
            .headers(Map.of())
            .terminateWhenLost(true)
            .build();
    final List<GameRelayEnvelope> received = new CopyOnWriteArrayList<>();
    final List<String> closeReasons = new CopyOnWriteArrayList<>();
    stranger.addListener(GameRelayEnvelope.TYPE, received::add);
    stranger.addConnectionTerminatedListener(closeReasons::add);
    stranger.connect();

    stranger.sendMessage(
        new GameRelayEnvelope(
            "game", null, null, GameRelayEnvelope.TYPE_JOIN, GSON.toJson(new JoinPayload("host"))));

    await().until(() -> closeReasons.size() == 1);
    assertThat(closeReasons)
        .containsExactly("No valid pass for this game. Join it again from the lobby.");
    assertThat(received).isEmpty();
  }
}
