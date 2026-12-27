package games.strategy.net.websocket.transport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import games.strategy.engine.framework.startup.mc.messages.ModeratorMessage;
import games.strategy.engine.message.json.HasEndPointImplementor;
import games.strategy.engine.message.json.MessageFrames;
import games.strategy.net.IConnectionChangeListener;
import games.strategy.net.IMessageListener;
import games.strategy.net.INode;
import java.io.IOException;
import java.io.Serializable;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.annotation.Nullable;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.triplea.game.server.GameRelayServer;
import org.triplea.game.server.relay.GameRelayEnvelope;
import org.triplea.http.client.web.socket.GenericWebSocketClient;
import org.triplea.java.Interruptibles;

/**
 * Exercises the websocket transport pair ({@link WebsocketServerMessenger} + two {@link
 * WebsocketClientMessenger}s) over a real {@link GameRelayServer} on localhost, mirroring the
 * socket {@code MessengerIntegrationTest}.
 *
 * <p>The tests share one host and two clients for speed; tests that end a connection use an extra
 * client or their own relay.
 */
class WebsocketMessengerIntegrationTest {
  private static final GameRelayServer relay = new GameRelayServer(0);
  private static final String GAME_ID = "integration-game";
  private static final Duration TIMEOUT = Duration.ofSeconds(10);
  private static URI relayUri;

  private static WebsocketServerMessenger server;
  private static WebsocketClientMessenger client1;
  private static WebsocketClientMessenger client2;

  private static final CollectingListener serverListener = new CollectingListener();
  private static final CollectingListener client1Listener = new CollectingListener();
  private static final CollectingListener client2Listener = new CollectingListener();

  @BeforeAll
  static void startRelayAndTrio() throws Exception {
    relay.start();
    relayUri = GameRelayServer.createLocalhostConnectionUri(relay.getPort());
    // The host must join first so the relay designates it as host.
    server = new WebsocketServerMessenger(relayUri, GAME_ID, "host");
    client1 = new WebsocketClientMessenger(relayUri, GAME_ID, "client1");
    client2 = new WebsocketClientMessenger(relayUri, GAME_ID, "client2");
    server.addMessageListener(serverListener);
    client1.addMessageListener(client1Listener);
    client2.addMessageListener(client2Listener);

    // All three agree the server node is the host.
    assertThat(client1.getServerNode()).isEqualTo(server.getLocalNode());
    assertThat(client2.getServerNode()).isEqualTo(server.getLocalNode());
    assertThat(server.getServerNode()).isEqualTo(server.getLocalNode());

    await().atMost(TIMEOUT).until(() -> server.currentNodes().size() == 3);
    await().atMost(TIMEOUT).until(() -> client1.currentNodes().size() == 3);
    await().atMost(TIMEOUT).until(() -> client2.currentNodes().size() == 3);
  }

  @AfterAll
  static void tearDown() {
    shutDownQuietly(client1);
    shutDownQuietly(client2);
    shutDownQuietly(server);
    relay.stop();
  }

  @BeforeEach
  void resetListeners() {
    serverListener.clear();
    client1Listener.clear();
    client2Listener.clear();
    // Every test starts from the steady 3-node trio.
    await().atMost(TIMEOUT).until(() -> server.currentNodes().size() == 3);
  }

  @Test
  @DisplayName("All three peers see a node count of 3")
  void allPeersSeeThreeNodes() {
    assertThat(server.getNodes()).hasSize(3);
    assertThat(client1.currentNodes()).hasSize(3);
    assertThat(client2.currentNodes()).hasSize(3);
  }

  @Test
  @DisplayName("Server to client delivers to only the addressed client")
  void serverToClient() {
    server.send(frame("hello"), client1.getLocalNode());

    client1Listener.await(1);
    assertThat(client1Listener.messages()).containsExactly(frame("hello"));
    assertThat(client1Listener.senders()).containsExactly(server.getLocalNode());
    assertThat(client2Listener.messages()).isEmpty();
  }

  @Test
  @DisplayName("A prepared message is sent only when its action runs")
  void preparedMessageWaitsForItsAction() {
    final Runnable send = server.prepareSend(frame("prepared"), client1.getLocalNode());
    server.send(frame("direct"), client1.getLocalNode());

    send.run();

    client1Listener.await(2);
    assertThat(client1Listener.messages()).containsExactly(frame("direct"), frame("prepared"));
  }

  @Test
  @DisplayName("Client to server delivers to only the server")
  void clientToServer() {
    client1.send(frame("hello"), server.getLocalNode());

    serverListener.await(1);
    assertThat(serverListener.messages()).containsExactly(frame("hello"));
    assertThat(serverListener.senders()).containsExactly(client1.getLocalNode());
    assertThat(client2Listener.messages()).isEmpty();
  }

  @Test
  @DisplayName("A client drops what another client sends, directly or to all")
  void clientToClient() {
    client1.send(frame("to client2"), client2.getLocalNode());
    client1.send(frame("to all"), null);
    // The relay has passed on what client1 sent before, so the client receives this last
    serverListener.await(1);
    server.send(frame("from the host"), client2.getLocalNode());

    client2Listener.await(1);
    assertThat(client2Listener.messages()).containsExactly(frame("from the host"));
    assertThat(serverListener.messages()).containsExactly(frame("to all"));
  }

  @Test
  @DisplayName("A broadcast reaches every other peer but not the sender")
  void broadcastReachesOthersExcludingSender() {
    server.send(frame("broadcast"), null);

    client1Listener.await(1);
    client2Listener.await(1);
    assertThat(client1Listener.messages()).containsExactly(frame("broadcast"));
    assertThat(client2Listener.messages()).containsExactly(frame("broadcast"));
    assertThat(serverListener.messages()).isEmpty();
  }

  /**
   * {@link games.strategy.net.IMessenger} promises in-order delivery, and game state depends on it:
   * changes applied out of order corrupt the receiver's game data.
   */
  @Test
  @DisplayName("Messages from one sender arrive in the order they were sent")
  void messagesArriveInSendOrder() {
    final List<Serializable> sent = new ArrayList<>();
    for (int i = 0; i < 2000; i++) {
      sent.add(frame("hello " + i));
      client1.send(sent.get(i), server.getLocalNode());
    }

    serverListener.await(2000);
    assertThat(serverListener.messages()).isEqualTo(sent);
  }

  @Test
  @DisplayName("A message round-trips by value, not by reference")
  void messageRoundTripsByValue() {
    final Serializable sent = ModeratorMessage.newBan("client2");
    server.send(sent, client1.getLocalNode());

    client1Listener.await(1);
    final Serializable received = client1Listener.messages().get(0);
    assertThat(received).isEqualTo(sent);
    assertThat(received).isNotSameAs(sent);
  }

  @Test
  @DisplayName("A client disconnect drops node count and fires connectionRemoved on others")
  void disconnectDropsNodeCountAndFiresConnectionChange() throws Exception {
    final AtomicInteger removed = new AtomicInteger();
    final IConnectionChangeListener listener =
        new IConnectionChangeListener() {
          @Override
          public void connectionAdded(final INode to) {}

          @Override
          public void connectionRemoved(final INode to) {
            removed.incrementAndGet();
          }
        };
    server.addConnectionChangeListener(listener);
    try {
      final WebsocketClientMessenger transient3 =
          new WebsocketClientMessenger(relayUri, GAME_ID, "transient");
      await().atMost(TIMEOUT).until(() -> server.currentNodes().size() == 4);

      transient3.shutDown();

      await().atMost(TIMEOUT).until(() -> server.currentNodes().size() == 3);
      await().atMost(TIMEOUT).until(() -> client1.currentNodes().size() == 3);
      await().atMost(TIMEOUT).until(() -> removed.get() >= 1);
    } finally {
      server.removeConnectionChangeListener(listener);
    }
  }

  @Test
  @DisplayName("shutDown closes cleanly: isConnected() false afterward, idempotent, no throw")
  void shutDownClosesCleanly() throws Exception {
    final WebsocketClientMessenger transient3 =
        new WebsocketClientMessenger(relayUri, GAME_ID, "shutdown-clean");
    assertThat(transient3.isConnected()).isTrue();

    transient3.shutDown();
    assertThat(transient3.isConnected()).isFalse();

    // A second shutDown must be a safe no-op (idempotent resource release).
    transient3.shutDown();
    assertThat(transient3.isConnected()).isFalse();
  }

  @Test
  @DisplayName("Messengers release their threads and connections when they shut down")
  void manySequentialTriosCreatedAndTornDownWithoutHang() {
    // Unreleased OkHttp pools hang this well before 120 connections.
    assertTimeoutPreemptively(
        Duration.ofSeconds(120),
        () -> {
          for (int i = 0; i < 40; i++) {
            final String gameId = "leak-test-" + i;
            final WebsocketServerMessenger host =
                new WebsocketServerMessenger(relayUri, gameId, "host");
            final WebsocketClientMessenger c1 =
                new WebsocketClientMessenger(relayUri, gameId, "c1");
            final WebsocketClientMessenger c2 =
                new WebsocketClientMessenger(relayUri, gameId, "c2");

            c1.shutDown();
            c2.shutDown();
            host.shutDown();

            assertThat(c1.isConnected()).isFalse();
            assertThat(c2.isConnected()).isFalse();
            assertThat(host.isConnected()).isFalse();
          }
        });
  }

  @Test
  @DisplayName("Relay death under a connected client fires its error listener (fail-fast)")
  void relayDeathFiresClientErrorListener() throws Exception {
    final GameRelayServer deadRelay = new GameRelayServer(0);
    deadRelay.start();
    final URI deadUri = GameRelayServer.createLocalhostConnectionUri(deadRelay.getPort());

    final WebsocketServerMessenger deadHost =
        new WebsocketServerMessenger(deadUri, "relay-death", "host");
    final WebsocketClientMessenger deadClient =
        new WebsocketClientMessenger(deadUri, "relay-death", "client");
    final AtomicBoolean clientErrored = new AtomicBoolean(false);
    deadClient.addErrorListener(cause -> clientErrored.set(true));

    try {
      // Kill the relay out from under a live connection: an unexpected drop, not a client shutDown.
      deadRelay.stop();

      await().atMost(TIMEOUT).untilTrue(clientErrored);
      await().atMost(TIMEOUT).until(() -> !deadClient.isConnected());
    } finally {
      shutDownQuietly(deadClient);
      shutDownQuietly(deadHost);
      deadRelay.stop();
    }
  }

  @Test
  @DisplayName("A client is told when the host leaves")
  void hostLeavingFiresClientErrorListener() throws Exception {
    final WebsocketServerMessenger host = hostGame("host-leaves");
    final WebsocketClientMessenger client = joinGame("host-leaves", "client");
    final AtomicBoolean clientErrored = new AtomicBoolean(false);
    client.addErrorListener(cause -> clientErrored.set(true));

    host.shutDown();

    await().atMost(TIMEOUT).untilTrue(clientErrored);
    assertThat(client.isConnected()).isFalse();
  }

  @Test
  @DisplayName("A player whom the host removes is told so")
  void removedPlayerIsToldWhy() throws Exception {
    final WebsocketServerMessenger host = hostGame("removed-player");
    final WebsocketClientMessenger client = joinGame("removed-player", "client");
    final List<String> reasons = new CopyOnWriteArrayList<>();
    client.addErrorListener(cause -> reasons.add(cause.getMessage()));
    await().atMost(TIMEOUT).until(() -> host.getNodes().size() == 2);

    host.removeConnection(client.getLocalNode());

    await().atMost(TIMEOUT).until(() -> !reasons.isEmpty());
    assertThat(reasons).containsExactly("Removed by host");
    host.shutDown();
  }

  /** The host's game saves and ends when a player drops; without this it would wait forever. */
  @Test
  @DisplayName("A host that loses the relay is told once that each other player is gone")
  void hostLosingRelayReportsEveryPlayerAsRemoved() throws Exception {
    final WebsocketServerMessenger host = hostGame("host-loses-relay");
    final WebsocketClientMessenger clientA = joinGame("host-loses-relay", "clientA");
    final WebsocketClientMessenger clientB = joinGame("host-loses-relay", "clientB");
    try {
      await().atMost(TIMEOUT).until(() -> host.getNodes().size() == 3);
      final List<INode> removed = collectRemovedNodes(host);

      // A message that is over OkHttp's queue limit makes it close the host's connection.
      host.send(frame("€".repeat(6_000_000)), null);

      await().atMost(TIMEOUT).until(() -> removed.size() >= 2);
      assertThat(removed).containsExactlyInAnyOrder(clientA.getLocalNode(), clientB.getLocalNode());
      assertThat(host.getNodes()).containsExactly(host.getLocalNode());
    } finally {
      clientA.shutDown();
      clientB.shutDown();
      host.shutDown();
    }
  }

  @Test
  @DisplayName("A host that shuts down on purpose does not report players as gone")
  void hostShuttingDownReportsNobodyAsRemoved() throws Exception {
    final WebsocketServerMessenger host = hostGame("host-shuts-down");
    final WebsocketClientMessenger client = joinGame("host-shuts-down", "client");
    await().atMost(TIMEOUT).until(() -> host.getNodes().size() == 2);
    final List<INode> removed = collectRemovedNodes(host);
    final AtomicBoolean clientErrored = new AtomicBoolean(false);
    client.addErrorListener(cause -> clientErrored.set(true));

    host.shutDown();

    await().atMost(TIMEOUT).untilTrue(clientErrored);
    assertThat(removed).isEmpty();
  }

  @Test
  @DisplayName("Joining a game that nobody hosts fails, rather than making the client its host")
  void joiningGameWithoutHostFails() {
    assertThatThrownBy(() -> joinGame("nobody-hosts", "client"))
        .isInstanceOf(IOException.class)
        .hasMessageContaining("no game is being hosted there");
  }

  /** Such a host sends only its name, and the relay that it runs passes no version on. */
  @Test
  @DisplayName("Joining a host with an older release fails with what to do")
  void joiningAnOlderHostFails() {
    final GenericWebSocketClient olderHost = new GenericWebSocketClient(relayUri, Map.of());
    olderHost.connect();
    olderHost.sendMessage(
        new GameRelayEnvelope(
            "older-host", null, null, GameRelayEnvelope.TYPE_JOIN, "{'playerName':'host'}"));
    try {
      await()
          .untilAsserted(
              () ->
                  assertThatThrownBy(() -> joinGame("older-host", "client"))
                      .isInstanceOf(IOException.class)
                      .hasMessageContaining(
                          "The host has an older version of TripleA. Ask them to update it, then join again."));
    } finally {
      olderHost.shutdown();
    }
  }

  @Test
  @DisplayName("Hosting a game that already has a host fails")
  void hostingTheSameGameTwiceFails() {
    assertThatThrownBy(() -> hostGame(GAME_ID))
        .isInstanceOf(IOException.class)
        .hasMessageContaining("a game is already hosted there");
  }

  @Test
  @DisplayName("A banned player is disconnected, and refused at once when rejoining")
  void bannedPlayerIsDisconnectedAndCannotRejoin() throws Exception {
    // A relay of its own, because every client here shares the address that gets banned.
    final GameRelayServer banRelay = new GameRelayServer(0);
    banRelay.start();
    final URI uri = GameRelayServer.createLocalhostConnectionUri(banRelay.getPort());
    final WebsocketServerMessenger host = new WebsocketServerMessenger(uri, "ban", "host");
    try {
      final WebsocketClientMessenger victim = new WebsocketClientMessenger(uri, "ban", "victim");
      final AtomicBoolean victimErrored = new AtomicBoolean(false);
      victim.addErrorListener(cause -> victimErrored.set(true));
      await().atMost(TIMEOUT).until(() -> host.getNodes().size() == 2);

      host.banPlayer(victim.getLocalNode().getIpAddress(), null);
      await().atMost(TIMEOUT).untilTrue(victimErrored);
      await().atMost(TIMEOUT).until(() -> host.getNodes().size() == 1);

      assertTimeoutPreemptively(
          TIMEOUT,
          () ->
              assertThatThrownBy(() -> new WebsocketClientMessenger(uri, "ban", "victim"))
                  .isInstanceOf(IOException.class)
                  .hasMessageEndingWith("You have been banned"));
    } finally {
      host.shutDown();
      banRelay.stop();
    }
  }

  /** The host sends the starting game to each player, all at once. */
  @Test
  @DisplayName("Messages that are more than the connection can queue all arrive")
  void severalLargeMessagesAtOnce() {
    final Serializable game = frame("x".repeat(5_000_000));
    for (int i = 0; i < 3; i++) {
      server.send(game, client1.getLocalNode());
      server.send(game, client2.getLocalNode());
    }
    server.send(frame("last"), client1.getLocalNode());

    client1Listener.await(4);
    client2Listener.await(3);
    assertThat(client1Listener.messages()).containsExactly(game, game, game, frame("last"));
    assertThat(server.isConnected()).isTrue();
  }

  /** A program that joined the game can send any text as a game message. */
  @Test
  @DisplayName("What is no message is dropped, and later messages arrive")
  void whatIsNoMessageIsDropped() throws Exception {
    final WebsocketServerMessenger host = hostGame("malformed");
    final CollectingListener hostListener = new CollectingListener();
    host.addMessageListener(hostListener);
    final WebsocketClientMessenger client = joinGame("malformed", "client");
    final GenericWebSocketClient stranger = new GenericWebSocketClient(relayUri, Map.of());
    try {
      stranger.connect();
      sendToRelay(
          stranger,
          GameRelayEnvelope.TYPE_JOIN,
          "{'playerName':'stranger','messagesVersion':" + MessageFrames.VERSION + "}");
      final String good = MessageFrames.toJson(frame("from the stranger"));
      for (final String payload :
          Arrays.asList(
              null,
              "",
              "hello",
              // the start of a Java object
              Base64.getEncoder().encodeToString(new byte[] {(byte) 0xAC, (byte) 0xED, 0, 5, 115}),
              good.substring(0, good.length() - 3),
              good.replace("hasEndPointImplementor", "unknown"),
              "{\"a\":".repeat(100_000) + "1" + "}".repeat(100_000),
              good)) {
        sendToRelay(stranger, GameRelayEnvelope.TYPE_GAME, payload);
      }

      hostListener.await(1);
      client.send(frame("from the client"), client.getServerNode());
      hostListener.await(2);
      assertThat(hostListener.messages())
          .containsExactly(frame("from the stranger"), frame("from the client"));
    } finally {
      stranger.shutdown();
      client.shutDown();
      host.shutDown();
    }
  }

  private static void sendToRelay(
      final GenericWebSocketClient client, final String type, final @Nullable String payload) {
    client.sendMessage(new GameRelayEnvelope("malformed", null, null, type, payload));
  }

  /** The host stops its game in this callback, which needs replies from the remaining clients. */
  @Test
  @DisplayName("Messages keep arriving while a connection change listener blocks")
  void blockedConnectionListenerDoesNotHoldUpMessages() throws Exception {
    final WebsocketServerMessenger host = hostGame("blocked-listener");
    final CollectingListener hostListener = new CollectingListener();
    host.addMessageListener(hostListener);
    final CountDownLatch release = new CountDownLatch(1);
    host.addConnectionChangeListener(
        new IConnectionChangeListener() {
          @Override
          public void connectionAdded(final INode to) {
            Interruptibles.await(release);
          }

          @Override
          public void connectionRemoved(final INode to) {}
        });
    final WebsocketClientMessenger client = joinGame("blocked-listener", "client");
    try {
      client.send(frame("hello"), client.getServerNode());

      hostListener.await(1);
      assertThat(hostListener.messages()).containsExactly(frame("hello"));
    } finally {
      release.countDown();
      client.shutDown();
      host.shutDown();
    }
  }

  private static List<INode> collectRemovedNodes(final RelayMessenger messenger) {
    final List<INode> removed = new CopyOnWriteArrayList<>();
    messenger.addConnectionChangeListener(
        new IConnectionChangeListener() {
          @Override
          public void connectionAdded(final INode to) {}

          @Override
          public void connectionRemoved(final INode to) {
            removed.add(to);
          }
        });
    return removed;
  }

  private static WebsocketServerMessenger hostGame(final String gameId) throws IOException {
    return new WebsocketServerMessenger(relayUri, gameId, "host");
  }

  private static WebsocketClientMessenger joinGame(final String gameId, final String name)
      throws IOException {
    return new WebsocketClientMessenger(relayUri, gameId, name);
  }

  private static void shutDownQuietly(final RelayMessenger messenger) {
    if (messenger != null) {
      try {
        messenger.shutDown();
      } catch (final RuntimeException ignored) {
        // best-effort teardown
      }
    }
  }

  private static Serializable frame(final String text) {
    return new HasEndPointImplementor(text);
  }

  private static final class CollectingListener implements IMessageListener {
    private final List<Serializable> messages = new CopyOnWriteArrayList<>();
    private final List<INode> senders = new CopyOnWriteArrayList<>();

    @Override
    public void messageReceived(final Serializable msg, final INode from) {
      messages.add(msg);
      senders.add(from);
    }

    void clear() {
      messages.clear();
      senders.clear();
    }

    List<Serializable> messages() {
      return List.copyOf(messages);
    }

    List<INode> senders() {
      return List.copyOf(senders);
    }

    void await(final int count) {
      Awaitility.await().atMost(TIMEOUT).until(() -> messages.size() >= count);
    }
  }
}
