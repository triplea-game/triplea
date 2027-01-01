package org.triplea.game.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.google.gson.Gson;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.triplea.game.server.relay.GameRelayEnvelope;
import org.triplea.game.server.relay.JoinProof;
import org.triplea.game.server.relay.RelayControl.ChallengePayload;
import org.triplea.game.server.relay.RelayControl.JoinPayload;
import org.triplea.game.server.relay.RelayControl.ProofPayload;
import org.triplea.http.client.lobby.game.relay.Ed25519;
import org.triplea.http.client.lobby.game.relay.JoinPass;
import org.triplea.http.client.lobby.game.relay.JoinPassSigner;
import org.triplea.http.client.web.socket.GenericWebSocketClient;

/**
 * Runs a relay as its own process, as on a server, with a {@link FakeLobby} and with players who
 * come through a proxy. Only another process can be sent the signals that stop a relay.
 */
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "Has no signals")
class RelayServerMainTest {
  private static final Gson GSON = new Gson();

  private final KeyPair lobbyKeys = Ed25519.generateKeyPair();
  @TempDir private Path tempDir;
  private FakeLobby lobby;
  private int relayPort;
  private Process relay;
  private final List<Player> players = new CopyOnWriteArrayList<>();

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
                "TRIPLEA_RELAY_TRUSTED_PROXIES",
                "127.0.0.1",
                "TRIPLEA_RELAY_PORT",
                String.valueOf(relayPort),
                "TRIPLEA_RELAY_BIND_ADDRESS",
                "127.0.0.1"));
    relay =
        builder
            .redirectErrorStream(true)
            .redirectOutput(tempDir.resolve("relay.log").toFile())
            .start();
    await().until(() -> !lobby.acceptedKeepAlives.isEmpty() && lobby.banConnectionCount() == 1);
  }

  @AfterEach
  void stopAll() throws IOException, InterruptedException {
    players.forEach(player -> player.client.shutdown());
    relay.destroyForcibly();
    lobby.close();
    // Shown only if the test failed.
    System.out.println(Files.readString(tempDir.resolve("relay.log")));
  }

  /** Unlike {@link Process#destroy}, leaves the relay's output open. */
  private void sendSigterm() {
    relay.toHandle().destroy();
  }

  private boolean lobbyKnowsRelayIsDraining() {
    return lobby.acceptedKeepAlives.getLast().keepAlive().draining();
  }

  private Player join(final String address, final String gameId, final String name, boolean host) {
    final Player player = new Player(address, gameId, name, host);
    players.add(player);
    return player;
  }

  @Test
  @DisplayName("At SIGTERM the relay takes no new games, and stops when the last one is over")
  void drain() throws Exception {
    final Player host = join("192.0.2.1", "game", "host", true);
    await().until(() -> host.has(GameRelayEnvelope.TYPE_WELCOME));

    sendSigterm();

    await().until(this::lobbyKnowsRelayIsDraining);
    assertThat(lobby.acceptedKeepAlives.getLast().keepAlive().gameCount()).isEqualTo(1);
    final Player newHost = join("192.0.2.2", "new-game", "new host", true);
    final Player guest = join("192.0.2.3", "game", "guest", false);
    await().until(() -> guest.has(GameRelayEnvelope.TYPE_WELCOME));
    await().until(() -> newHost.has(GameRelayEnvelope.TYPE_CHALLENGE));
    assertThat(newHost.has(GameRelayEnvelope.TYPE_WELCOME)).isFalse();
    assertThat(relay.isAlive()).isTrue();

    host.client.shutdown();

    assertThat(relay.waitFor(10, TimeUnit.SECONDS)).isTrue();
    assertThat(relay.exitValue()).isZero();
  }

  @Test
  @DisplayName("A second SIGTERM stops the relay at once, whatever games it carries")
  void secondSignal() throws Exception {
    final Player host = join("192.0.2.1", "game", "host", true);
    await().until(() -> host.has(GameRelayEnvelope.TYPE_WELCOME));
    sendSigterm();
    await().until(this::lobbyKnowsRelayIsDraining);
    assertThat(relay.isAlive()).isTrue();

    sendSigterm();

    assertThat(relay.waitFor(3, TimeUnit.SECONDS)).isTrue();
    assertThat(relay.exitValue()).isZero();
  }

  @Test
  @DisplayName("Without games, the relay tells the lobby and stops")
  void drainWithoutGames() throws Exception {
    sendSigterm();

    assertThat(relay.waitFor(10, TimeUnit.SECONDS)).isTrue();
    assertThat(relay.exitValue()).isZero();
    assertThat(lobbyKnowsRelayIsDraining()).isTrue();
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
  @DisplayName("The lobby's ban hits the player at that address, not others behind the same proxy")
  void ban() throws Exception {
    final Player host = join("192.0.2.1", "game", "host", true);
    await().until(() -> host.has(GameRelayEnvelope.TYPE_WELCOME));
    final Player guest = join("192.0.2.2", "game", "guest", false);
    await().until(() -> guest.has(GameRelayEnvelope.TYPE_WELCOME));

    lobby.sendBan("192.0.2.2");

    await().until(() -> guest.closedForever);
    assertThat(host.client.isOpen()).isTrue();
    final Player guestAgain = join("192.0.2.2", "game", "guest", false);
    await().until(() -> guestAgain.closedForever);
    assertThat(guestAgain.has(GameRelayEnvelope.TYPE_WELCOME)).isFalse();
  }

  @Test
  @DisplayName("Given the lobby's keys, the relay lets in nobody without a pass from the lobby")
  void passIsNeeded() {
    final GenericWebSocketClient stranger =
        GenericWebSocketClient.builder()
            .websocketUri(URI.create("ws://localhost:" + relayPort))
            .errorHandler(error -> {})
            .headers(Map.of("X-Forwarded-For", "192.0.2.9"))
            .terminateWhenLost(true)
            .build();
    final List<GameRelayEnvelope> received = new CopyOnWriteArrayList<>();
    final List<String> closeReasons = new CopyOnWriteArrayList<>();
    stranger.addListener(GameRelayEnvelope.TYPE, received::add);
    stranger.addConnectionTerminatedListener(closeReasons::add);
    stranger.connect();

    stranger.sendMessage(
        new GameRelayEnvelope(
            "game",
            null,
            null,
            GameRelayEnvelope.TYPE_JOIN,
            GSON.toJson(new JoinPayload("host", null, 1))));

    await().until(() -> closeReasons.size() == 1);
    assertThat(closeReasons)
        .containsExactly("No valid pass for this game. Join it again from the lobby.");
    assertThat(received).isEmpty();
  }

  /** Joins a game with a pass from the lobby, through a proxy that says it is at an address. */
  private final class Player {
    private final GenericWebSocketClient client;
    private final List<GameRelayEnvelope> received = new CopyOnWriteArrayList<>();
    private volatile boolean closedForever = false;

    Player(final String address, final String gameId, final String name, final boolean host) {
      final KeyPair keys = Ed25519.generateKeyPair();
      final long now = Instant.now().getEpochSecond();
      final String pass =
          new JoinPassSigner(lobbyKeys.getPrivate(), lobbyKeys.getPublic())
              .sign(
                  new JoinPass(
                      gameId, name, host, Ed25519.toText(keys.getPublic()), now, now + 300));
      client =
          GenericWebSocketClient.builder()
              .websocketUri(URI.create("ws://localhost:" + relayPort))
              .errorHandler(error -> {})
              .headers(Map.of("X-Forwarded-For", address))
              .build();
      client.addConnectionTerminatedListener(reason -> closedForever = true);
      client.addListener(
          GameRelayEnvelope.TYPE,
          message -> {
            received.add(message);
            if (GameRelayEnvelope.TYPE_CHALLENGE.equals(message.type())) {
              final String challenge =
                  GSON.fromJson(message.payload(), ChallengePayload.class).challenge();
              send(
                  GameRelayEnvelope.TYPE_PROOF,
                  new ProofPayload(JoinProof.sign(keys.getPrivate(), gameId, challenge)));
            }
          });
      client.connect();
      send(GameRelayEnvelope.TYPE_JOIN, new JoinPayload(null, pass, 1));
    }

    private void send(final String type, final Object payload) {
      client.sendMessage(new GameRelayEnvelope(null, null, null, type, GSON.toJson(payload)));
    }

    private boolean has(final String type) {
      return received.stream().anyMatch(message -> type.equals(message.type()));
    }
  }
}
