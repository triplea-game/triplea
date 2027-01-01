package org.triplea.game.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.gson.Gson;
import java.io.IOException;
import java.net.BindException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.security.KeyPair;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.triplea.game.server.relay.GameRelayEnvelope;
import org.triplea.game.server.relay.JoinProof;
import org.triplea.game.server.relay.RelayControl.BootPayload;
import org.triplea.game.server.relay.RelayControl.ChallengePayload;
import org.triplea.game.server.relay.RelayControl.JoinPayload;
import org.triplea.game.server.relay.RelayControl.ProofPayload;
import org.triplea.game.server.relay.RelayControl.WelcomePayload;
import org.triplea.http.client.lobby.game.relay.Ed25519;
import org.triplea.http.client.lobby.game.relay.JoinPass;
import org.triplea.http.client.lobby.game.relay.JoinPassSigner;
import org.triplea.http.client.lobby.game.relay.JoinPassVerifier;
import org.triplea.http.client.web.socket.GenericWebSocketClient;

/**
 * Exercises the multi-game relay against a real relay server with real websocket clients. Each test
 * uses its own game-ids so tests sharing the one static relay do not interfere.
 */
class GameRelayServerTest {
  private static final GameRelayServer gameRelayServer = new GameRelayServer(0);
  private static final Gson GSON = new Gson();
  private static final Duration TIMEOUT = Duration.ofSeconds(5);

  private final List<RelayTestClient> clients = new ArrayList<>();

  @BeforeAll
  static void startServer() throws IOException {
    gameRelayServer.start();
  }

  @AfterAll
  static void stopServer() {
    gameRelayServer.stop();
  }

  @AfterEach
  void closeClients() {
    clients.forEach(client -> client.client.close());
    clients.clear();
  }

  private RelayTestClient joinGame(final String gameId, final String name) {
    final RelayTestClient client = new RelayTestClient(gameId, name);
    clients.add(client);
    return client;
  }

  @Test
  @DisplayName("A broadcast is delivered only within its game, never across game-ids")
  void broadcastStaysWithinGame() {
    final RelayTestClient gameAHost = joinGame("gameA", "a-host");
    final RelayTestClient gameAMember = joinGame("gameA", "a-member");
    final RelayTestClient gameBHost = joinGame("gameB", "b-host");
    final RelayTestClient gameBMember = joinGame("gameB", "b-member");

    gameAHost.broadcastGame("hello-A");
    gameBHost.broadcastGame("hello-B");

    gameAMember.awaitGameMessages(1);
    gameBMember.awaitGameMessages(1);

    assertThat(gameAMember.gamePayloads()).containsExactly("hello-A");
    assertThat(gameBMember.gamePayloads()).containsExactly("hello-B");
    // The sender never receives its own broadcast.
    assertThat(gameAHost.gamePayloads()).isEmpty();
    assertThat(gameBHost.gamePayloads()).isEmpty();
  }

  @Test
  @DisplayName("A 'to'-addressed message reaches only the addressed node")
  void directMessageReachesOnlyTarget() {
    final RelayTestClient host = joinGame("directGame", "host");
    final RelayTestClient target = joinGame("directGame", "target");
    final RelayTestClient bystander = joinGame("directGame", "bystander");

    host.sendGameTo(target.nodeId, "for-target");

    target.awaitGameMessages(1);
    assertThat(target.gamePayloads()).containsExactly("for-target");
    assertThat(bystander.gamePayloads()).isEmpty();
    assertThat(host.gamePayloads()).isEmpty();
  }

  @Test
  @DisplayName("First joiner of a game is host; a later joiner is not")
  void firstJoinerIsHost() {
    final RelayTestClient first = joinGame("hostGame", "first");
    final RelayTestClient second = joinGame("hostGame", "second");

    assertThat(first.host).isTrue();
    assertThat(second.host).isFalse();
  }

  @Test
  @DisplayName("BOOT from the host removes the target; the target stops receiving game traffic")
  void hostCanBoot() {
    final RelayTestClient host = joinGame("bootGame", "host");
    final RelayTestClient target = joinGame("bootGame", "target");
    // Host sees the member join before booting it.
    host.awaitMessages(GameRelayEnvelope.TYPE_MEMBER_JOINED, 1);

    host.boot(target.nodeId, false);

    Awaitility.await().atMost(TIMEOUT).until(() -> gameRelayServer.memberCount("bootGame") == 1);
    host.awaitMessages(GameRelayEnvelope.TYPE_MEMBER_LEFT, 1);

    // A subsequent broadcast never reaches the booted node.
    host.broadcastGame("after-boot");
    assertThat(target.gamePayloads()).isEmpty();
  }

  @Test
  @DisplayName("Starting on a port that is in use fails instead of leaving no relay running")
  void startFailsWhenPortIsInUse() {
    final GameRelayServer second = new GameRelayServer(gameRelayServer.getPort());

    assertThatThrownBy(second::start).isInstanceOf(BindException.class);
  }

  @Test
  @DisplayName("A relay can start on the port of one that stopped with a client connected")
  void portCanBeReusedAfterStop() throws IOException {
    final GameRelayServer first = new GameRelayServer(0);
    first.start();
    final int port = first.getPort();
    final GenericWebSocketClient client =
        new GenericWebSocketClient(GameRelayServer.createLocalhostConnectionUri(port), Map.of());
    client.connect();
    Awaitility.await().atMost(TIMEOUT).until(client::isOpen);
    first.stop();
    client.close();

    final GameRelayServer second = new GameRelayServer(port);
    second.start();
    second.stop();
  }

  /** Uses Java's own client, because ours connects again when it is disconnected. */
  @Test
  @DisplayName("A large message before joining closes the connection")
  void largeMessageBeforeJoiningIsRefused() throws Exception {
    // Not with which code: the end of the connection can overtake the frame that says so.
    final CompletableFuture<Void> closed = new CompletableFuture<>();
    try (HttpClient httpClient = HttpClient.newHttpClient()) {
      final WebSocket client =
          httpClient
              .newWebSocketBuilder()
              .buildAsync(
                  GameRelayServer.createLocalhostConnectionUri(gameRelayServer.getPort()),
                  new WebSocket.Listener() {
                    @Override
                    public CompletionStage<?> onClose(
                        final WebSocket webSocket, final int code, final String reason) {
                      closed.complete(null);
                      return null;
                    }

                    @Override
                    public void onError(final WebSocket webSocket, final Throwable error) {
                      closed.complete(null);
                    }
                  })
              .get(5, TimeUnit.SECONDS);

      client.sendText("x".repeat(10_000), true);

      assertThat(closed).succeedsWithin(TIMEOUT);
    }
  }

  private static GameRelayServer startRelayWithPasses(final KeyPair lobbyKeys) throws IOException {
    final GameRelayServer relay =
        new GameRelayServer(
            new InetSocketAddress(InetAddress.getLoopbackAddress(), 0),
            new JoinPassVerifier(List.of(lobbyKeys.getPublic())),
            Set.of());
    relay.start();
    return relay;
  }

  /** Joins a game as its host. The last message that is received is then the WELCOME. */
  private static GenericWebSocketClient joinWithPass(
      final GameRelayServer relay,
      final KeyPair lobbyKeys,
      final String gameId,
      final List<GameRelayEnvelope> received) {
    final KeyPair playerKeys = Ed25519.generateKeyPair();
    final long now = Instant.now().getEpochSecond();
    final String pass =
        new JoinPassSigner(lobbyKeys.getPrivate(), lobbyKeys.getPublic())
            .sign(
                new JoinPass(
                    gameId, "host", true, Ed25519.toText(playerKeys.getPublic()), now, now + 1000));
    final GenericWebSocketClient client =
        new GenericWebSocketClient(
            GameRelayServer.createLocalhostConnectionUri(relay.getPort()), Map.of());
    client.addListener(GameRelayEnvelope.TYPE, received::add);
    client.connect();
    client.sendMessage(
        new GameRelayEnvelope(
            null,
            null,
            null,
            GameRelayEnvelope.TYPE_JOIN,
            GSON.toJson(new JoinPayload(null, pass, 1))));
    Awaitility.await().atMost(TIMEOUT).until(() -> received.size() == 1);
    final String challenge =
        GSON.fromJson(received.get(0).payload(), ChallengePayload.class).challenge();
    client.sendMessage(
        new GameRelayEnvelope(
            null,
            null,
            null,
            GameRelayEnvelope.TYPE_PROOF,
            GSON.toJson(
                new ProofPayload(JoinProof.sign(playerKeys.getPrivate(), gameId, challenge)))));
    Awaitility.await().atMost(TIMEOUT).until(() -> received.size() == 2);
    return client;
  }

  /**
   * Covers what the router's own tests leave out: that the server is given the lobby's keys, and
   * that joining lifts the limit on the size of messages.
   */
  @Test
  @DisplayName("With a pass from the lobby, a player joins and can then send large messages")
  void joinWithPass() throws IOException {
    final KeyPair lobbyKeys = Ed25519.generateKeyPair();
    final GameRelayServer relay = startRelayWithPasses(lobbyKeys);
    final List<GameRelayEnvelope> received = new CopyOnWriteArrayList<>();
    final GenericWebSocketClient client = joinWithPass(relay, lobbyKeys, "game", received);
    try {
      final WelcomePayload welcome = GSON.fromJson(received.get(1).payload(), WelcomePayload.class);
      assertThat(welcome.host()).isTrue();

      // Addressed to the sender itself, so that it comes back.
      client.sendMessage(
          new GameRelayEnvelope(
              null, welcome.nodeId(), null, GameRelayEnvelope.TYPE_GAME, "x".repeat(1_000_000)));
      Awaitility.await()
          .atMost(TIMEOUT)
          .until(() -> GameRelayEnvelope.TYPE_GAME.equals(received.getLast().type()));
      assertThat(received.getLast().payload()).hasSize(1_000_000);
    } finally {
      client.shutdown();
      relay.stop();
    }
  }

  @Test
  @DisplayName("On a relay with passes, one address can hold 30 connections, also with 30 passes")
  void connectionsPerAddress() throws IOException {
    final KeyPair lobbyKeys = Ed25519.generateKeyPair();
    final GameRelayServer relay = startRelayWithPasses(lobbyKeys);
    final List<GenericWebSocketClient> players = new ArrayList<>();
    try (HttpClient httpClient = HttpClient.newHttpClient()) {
      for (int i = 0; i < 30; i++) {
        players.add(joinWithPass(relay, lobbyKeys, "game " + i, new CopyOnWriteArrayList<>()));
      }

      assertThat(
              httpClient
                  .newWebSocketBuilder()
                  .buildAsync(
                      GameRelayServer.createLocalhostConnectionUri(relay.getPort()),
                      new WebSocket.Listener() {}))
          .failsWithin(TIMEOUT);
      assertThat(players).allMatch(GenericWebSocketClient::isOpen);
    } finally {
      players.forEach(GenericWebSocketClient::shutdown);
      relay.stop();
    }
  }

  /** A test harness client that connects, joins a game, and records received relay envelopes. */
  private static final class RelayTestClient {
    private final GenericWebSocketClient client;
    private final List<GameRelayEnvelope> received = new CopyOnWriteArrayList<>();
    private final String gameId;
    private String nodeId;
    private boolean host;

    private RelayTestClient(final String gameId, final String name) {
      this.gameId = gameId;
      client =
          new GenericWebSocketClient(
              GameRelayServer.createLocalhostConnectionUri(gameRelayServer.getPort()), Map.of());
      client.addListener(GameRelayEnvelope.TYPE, received::add);
      client.connect();
      join(name);
    }

    private void join(final String name) {
      client.sendMessage(
          new GameRelayEnvelope(
              gameId,
              null,
              null,
              GameRelayEnvelope.TYPE_JOIN,
              GSON.toJson(new JoinPayload(name, null, 1))));
      final GameRelayEnvelope welcome = awaitMessages(GameRelayEnvelope.TYPE_WELCOME, 1).get(0);
      final WelcomePayload welcomePayload = GSON.fromJson(welcome.payload(), WelcomePayload.class);
      nodeId = welcomePayload.nodeId();
      host = welcomePayload.host();
    }

    private void broadcastGame(final String payload) {
      client.sendMessage(
          new GameRelayEnvelope(gameId, null, nodeId, GameRelayEnvelope.TYPE_GAME, payload));
    }

    private void sendGameTo(final String toNodeId, final String payload) {
      client.sendMessage(
          new GameRelayEnvelope(gameId, toNodeId, nodeId, GameRelayEnvelope.TYPE_GAME, payload));
    }

    private void boot(final String targetNodeId, final boolean ban) {
      client.sendMessage(
          new GameRelayEnvelope(
              gameId,
              null,
              nodeId,
              GameRelayEnvelope.TYPE_BOOT,
              GSON.toJson(new BootPayload(targetNodeId, ban))));
    }

    private List<GameRelayEnvelope> messagesOfType(final String type) {
      return received.stream().filter(envelope -> type.equals(envelope.type())).toList();
    }

    private List<String> gamePayloads() {
      return messagesOfType(GameRelayEnvelope.TYPE_GAME).stream()
          .map(GameRelayEnvelope::payload)
          .toList();
    }

    private List<GameRelayEnvelope> awaitMessages(final String type, final int count) {
      Awaitility.await().atMost(TIMEOUT).until(() -> messagesOfType(type).size() >= count);
      return messagesOfType(type);
    }

    private void awaitGameMessages(final int count) {
      awaitMessages(GameRelayEnvelope.TYPE_GAME, count);
    }
  }
}
