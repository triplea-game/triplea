package games.strategy.net.websocket.transport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Named.named;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.google.gson.Gson;
import games.strategy.engine.message.json.HasEndPointImplementor;
import games.strategy.engine.message.json.MessageFrames;
import games.strategy.net.INode;
import java.io.IOException;
import java.io.Serializable;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.triplea.game.server.GameRelayServer;
import org.triplea.game.server.relay.GameRelayEnvelope;
import org.triplea.game.server.relay.RelayControl.JoinPayload;

/**
 * Runs the messengers with passes over a real relay server. {@link SignedRelaySessionTest} has the
 * details of what a member accepts; this covers that the messengers go by it, and what a player is
 * told.
 */
class SignedMessengerIntegrationTest {
  private static final Duration TIMEOUT = Duration.ofSeconds(10);

  private final FakeLobby lobby = new FakeLobby();
  private final GameRelayServer relay =
      new GameRelayServer(
          new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), lobby.passVerifier, Set.of());
  private final List<RelayMessenger> messengers = new ArrayList<>();
  private URI relayUri;

  @BeforeEach
  void startRelay() throws IOException {
    relay.start();
    relayUri = GameRelayServer.createLocalhostConnectionUri(relay.getPort());
  }

  @AfterEach
  void stopAll() {
    messengers.forEach(RelayMessenger::shutDown);
    relay.stop();
  }

  private WebsocketServerMessenger host(final URI uri, final RelayCredentials credentials)
      throws IOException {
    final var messenger = new WebsocketServerMessenger(uri, credentials);
    messengers.add(messenger);
    return messenger;
  }

  private WebsocketClientMessenger join(final URI uri, final RelayCredentials credentials)
      throws IOException {
    final var messenger = new WebsocketClientMessenger(uri, credentials);
    messengers.add(messenger);
    return messenger;
  }

  @Test
  @DisplayName("Players with passes exchange messages, and see who sent them")
  void messagesArrive() throws IOException {
    final WebsocketServerMessenger host = host(relayUri, lobby.hostPass("game", "host"));
    final WebsocketClientMessenger ann = join(relayUri, lobby.guestPass("game", "ann"));
    final WebsocketClientMessenger bob = join(relayUri, lobby.guestPass("game", "bob"));
    await().atMost(TIMEOUT).until(() -> host.getNodes().size() == 3);
    await().atMost(TIMEOUT).until(() -> bob.currentNodes().size() == 3);
    final List<String> receivedByAnn = collectMessages(ann);
    final List<String> receivedByHost = collectMessages(host);

    host.send(frame("one"), ann.getLocalNode());
    host.send(frame("two"), null);
    ann.send(frame("three"), ann.getServerNode());

    await().atMost(TIMEOUT).until(() -> receivedByAnn.size() == 2 && receivedByHost.size() == 1);
    assertThat(receivedByAnn).containsExactly("host: one", "host: two");
    assertThat(receivedByHost).containsExactly("ann: three");
    assertThat(ann.getServerNode()).isEqualTo(host.getLocalNode());
    assertThat(bob.currentNodes()).isEqualTo(host.getNodes());
  }

  @Test
  @DisplayName("Messages sent by several threads at once are numbered in the order they leave")
  void concurrentSenders() throws IOException {
    final WebsocketServerMessenger host = host(relayUri, lobby.hostPass("game", "host"));
    final WebsocketClientMessenger ann = join(relayUri, lobby.guestPass("game", "ann"));
    await().atMost(TIMEOUT).until(() -> host.getNodes().size() == 2);
    final List<String> receivedByAnn = collectMessages(ann);

    for (int i = 0; i < 4; i++) {
      Thread.startVirtualThread(
          () -> {
            for (int message = 0; message < 100; message++) {
              host.send(frame("x"), message % 2 == 0 ? ann.getLocalNode() : null);
            }
          });
    }

    await().atMost(TIMEOUT).until(() -> receivedByAnn.size() == 400);
    assertThat(ann.isConnected()).isTrue();
  }

  @Test
  @DisplayName("A large message arrives")
  void largeMessage() throws IOException {
    final WebsocketServerMessenger host = host(relayUri, lobby.hostPass("game", "host"));
    final WebsocketClientMessenger ann = join(relayUri, lobby.guestPass("game", "ann"));
    await().atMost(TIMEOUT).until(() -> host.getNodes().size() == 2);
    final List<String> received = collectMessages(ann);
    final String large = "x".repeat(8 * 1024 * 1024);

    host.send(frame(large), ann.getLocalNode());

    await().atMost(TIMEOUT).until(() -> received.size() == 1);
    assertThat(received.get(0)).hasSameSizeAs("host: " + large);
  }

  @Test
  @DisplayName("A player whom the relay refuses is told why")
  void refusalGivesReason() throws IOException {
    assertThatThrownBy(() -> join(relayUri, lobby.guestPass("game", "ann")))
        .isInstanceOf(IOException.class)
        .hasMessageEndingWith("The host has not joined this game yet. Try again in a moment.");

    final FakeLobby otherLobby = new FakeLobby();
    assertThatThrownBy(() -> join(relayUri, otherLobby.guestPass("game", "ann")))
        .isInstanceOf(IOException.class)
        .hasMessageEndingWith("No valid pass for this game. Join it again from the lobby.");
  }

  @ParameterizedTest
  @CsvSource({
    "1, This game is hosted with a newer version of TripleA. Update TripleA to join it.",
    "-1, 'The host has an older version of TripleA. Ask them to update it, then join again.'"
  })
  @DisplayName("A player with another release than the host reads the same with and without a pass")
  void playerWithAnotherRelease(final int hostIsAheadBy, final String reason) throws IOException {
    final GameRelayServer relayWithoutPasses = new GameRelayServer(0);
    relayWithoutPasses.start();
    final URI uriWithoutPasses =
        GameRelayServer.createLocalhostConnectionUri(relayWithoutPasses.getPort());
    try (TamperingProxy proxy = new TamperingProxy(relayUri);
        TamperingProxy proxyWithoutPasses = new TamperingProxy(uriWithoutPasses)) {
      proxy.toRelay = envelope -> List.of(withVersion(envelope, hostIsAheadBy));
      proxyWithoutPasses.toRelay = proxy.toRelay;
      host(proxy.getUri(), lobby.hostPass("game", "host"));
      messengers.add(new WebsocketServerMessenger(proxyWithoutPasses.getUri(), "game", "host"));

      assertThatThrownBy(() -> join(relayUri, lobby.guestPass("game", "ann")))
          .isInstanceOf(IOException.class)
          .hasMessageEndingWith(reason);
      assertThatThrownBy(() -> new WebsocketClientMessenger(uriWithoutPasses, "game", "ann"))
          .isInstanceOf(IOException.class)
          .hasMessageEndingWith(reason);
    } finally {
      relayWithoutPasses.stop();
    }
  }

  /** Has a JOIN say that it is from an older or a newer release. */
  private static GameRelayEnvelope withVersion(
      final GameRelayEnvelope envelope, final int versionsAhead) {
    if (!GameRelayEnvelope.TYPE_JOIN.equals(envelope.type())) {
      return envelope;
    }
    final Gson gson = new Gson();
    final JoinPayload join = gson.fromJson(envelope.payload(), JoinPayload.class);
    return copy(
        envelope,
        envelope.to(),
        gson.toJson(
            new JoinPayload(
                join.playerName(), join.pass(), join.messagesVersion() + versionsAhead)));
  }

  @Test
  @DisplayName("A player who is removed or banned, or whose host leaves, is told so")
  void disconnectionGivesReason() throws IOException {
    final WebsocketServerMessenger host = host(relayUri, lobby.hostPass("game", "host"));
    final WebsocketClientMessenger ann = join(relayUri, lobby.guestPass("game", "ann"));
    final WebsocketClientMessenger bob = join(relayUri, lobby.guestPass("game", "bob"));
    await().atMost(TIMEOUT).until(() -> host.getNodes().size() == 3);
    final List<String> annsErrors = collectErrors(ann);
    final List<String> bobsErrors = collectErrors(bob);

    host.removeConnection(ann.getLocalNode());
    await().atMost(TIMEOUT).until(() -> annsErrors.size() == 1);
    host.shutDown();
    await().atMost(TIMEOUT).until(() -> bobsErrors.size() == 1);

    assertThat(annsErrors).containsExactly("Removed by host");
    assertThat(bobsErrors).containsExactly("The host left the game");
  }

  @Test
  @DisplayName("The host takes nothing from a player it removed, also if the relay does not act")
  void removalWithoutTheRelay() throws IOException {
    try (TamperingProxy proxy = new TamperingProxy(relayUri)) {
      final WebsocketServerMessenger host = host(proxy.getUri(), lobby.hostPass("game", "host"));
      final WebsocketClientMessenger ann = join(relayUri, lobby.guestPass("game", "ann"));
      final WebsocketClientMessenger bob = join(relayUri, lobby.guestPass("game", "bob"));
      await().atMost(TIMEOUT).until(() -> host.getNodes().size() == 3);
      final List<String> receivedByHost = collectMessages(host);
      proxy.toRelay =
          envelope ->
              GameRelayEnvelope.TYPE_BOOT.equals(envelope.type()) ? List.of() : List.of(envelope);

      host.removeConnection(ann.getLocalNode());
      assertThat(host.getNodes()).doesNotContain(ann.getLocalNode());
      ann.send(frame("from ann"), ann.getServerNode());
      bob.send(frame("from bob"), bob.getServerNode());

      await().atMost(TIMEOUT).until(() -> !receivedByHost.isEmpty());
      assertThat(ann.isConnected()).isTrue();
      ann.send(frame("again"), ann.getServerNode());
      bob.send(frame("bob again"), bob.getServerNode());
      await().atMost(TIMEOUT).until(() -> receivedByHost.contains("bob: bob again"));
      assertThat(receivedByHost).containsExactly("bob: from bob", "bob: bob again");
    }
  }

  /** The caller asks for the server node right away, and remote calls go to it. */
  @Test
  @DisplayName("Joining takes until the host has answered, not only the relay")
  void joiningWaitsForTheHost() throws Exception {
    final WebsocketServerMessenger host = host(relayUri, lobby.hostPass("game", "host"));
    try (TamperingProxy proxy = new TamperingProxy(relayUri)) {
      final List<GameRelayEnvelope> held = new CopyOnWriteArrayList<>();
      proxy.toPlayer =
          envelope -> {
            if (GameRelayEnvelope.TYPE_GAME.equals(envelope.type())) {
              held.add(envelope);
              return List.of();
            }
            return List.of(envelope);
          };

      final CompletableFuture<WebsocketClientMessenger> joining =
          CompletableFuture.supplyAsync(
              () -> {
                try {
                  return join(proxy.getUri(), lobby.guestPass("game", "ann"));
                } catch (final IOException e) {
                  throw new UncheckedIOException(e);
                }
              });
      await().atMost(TIMEOUT).until(() -> held.size() == 1);
      Thread.sleep(500);
      assertThat(joining).isNotDone();

      proxy.toPlayer = envelope -> List.of(held.get(0), envelope);
      host.send(frame("anything"), null);
      assertThat(joining.get(10, TimeUnit.SECONDS).getServerNode()).isEqualTo(host.getLocalNode());
    }
  }

  @Test
  @DisplayName("A player can rejoin with the same pass, also while the old connection is open")
  void rejoin() throws IOException {
    final WebsocketServerMessenger host = host(relayUri, lobby.hostPass("game", "host"));
    final RelayCredentials annPass = lobby.guestPass("game", "ann");
    final WebsocketClientMessenger lost = join(relayUri, annPass);
    await().atMost(TIMEOUT).until(() -> host.getNodes().size() == 2);
    final List<String> errors = collectErrors(lost);

    final WebsocketClientMessenger ann = join(relayUri, annPass);

    await().atMost(TIMEOUT).until(() -> host.getNodes().contains(ann.getLocalNode()));
    assertThat(host.getNodes()).doesNotContain(lost.getLocalNode());
    await().atMost(TIMEOUT).until(() -> errors.size() == 1);
    assertThat(errors).containsExactly("You joined again from another connection");
    final List<String> received = collectMessages(ann);
    host.send(frame("hello"), ann.getLocalNode());
    await().atMost(TIMEOUT).until(() -> received.size() == 1);
  }

  @Test
  @DisplayName("Hosting takes a host's pass, and joining a guest's")
  void passForTheOtherRole() {
    assertThatThrownBy(() -> host(relayUri, lobby.guestPass("game", "ann")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> join(relayUri, lobby.hostPass("game", "host")))
        .isInstanceOf(IllegalArgumentException.class);
  }

  /** The host sends "one", "two", "three", and each case is what a relay does to them. */
  @SuppressWarnings("unused")
  private static List<Arguments> tampering() {
    final AtomicInteger dropped = new AtomicInteger();
    final AtomicInteger repeated = new AtomicInteger();
    final List<GameRelayEnvelope> waiting = new CopyOnWriteArrayList<>();
    return List.of(
        tampering(
            "alters",
            0,
            envelope ->
                List.of(copy(envelope, envelope.to(), MessageFrames.toJson(frame("other"))))),
        tampering(
            "drops the first",
            0,
            envelope -> dropped.getAndIncrement() == 0 ? List.of() : List.of(envelope)),
        tampering(
            "repeats the first",
            1,
            envelope ->
                repeated.getAndIncrement() == 0 ? List.of(envelope, envelope) : List.of(envelope)),
        tampering(
            "swaps the first two",
            0,
            envelope -> {
              waiting.add(envelope);
              return waiting.size() == 2 ? List.of(envelope, waiting.get(0)) : List.of();
            }),
        tampering(
            "passes them off as sent to everyone",
            0,
            envelope -> List.of(copy(envelope, null, envelope.payload()))));
  }

  private static Arguments tampering(
      final String name,
      final int expectedMessages,
      final Function<GameRelayEnvelope, List<GameRelayEnvelope>> change) {
    return arguments(named(name, change), expectedMessages);
  }

  @ParameterizedTest
  @MethodSource
  @DisplayName("A tampered message does not arrive, and the guest leaves with a clear message")
  void tampering(
      final Function<GameRelayEnvelope, List<GameRelayEnvelope>> change, final int expectedMessages)
      throws IOException {
    final WebsocketServerMessenger host = host(relayUri, lobby.hostPass("game", "host"));
    try (TamperingProxy proxy = new TamperingProxy(relayUri)) {
      final WebsocketClientMessenger ann = join(proxy.getUri(), lobby.guestPass("game", "ann"));
      final List<String> received = collectMessages(ann);
      final List<String> errors = collectErrors(ann);
      await().atMost(TIMEOUT).until(() -> host.getNodes().size() == 2);
      proxy.toPlayer =
          envelope ->
              GameRelayEnvelope.TYPE_GAME.equals(envelope.type())
                  ? change.apply(envelope)
                  : List.of(envelope);

      host.send(frame("one"), ann.getLocalNode());
      host.send(frame("two"), ann.getLocalNode());
      host.send(frame("three"), ann.getLocalNode());

      await().atMost(TIMEOUT).until(() -> errors.size() == 1);
      assertThat(errors)
          .containsExactly(
              "The connection to the host is broken: a message was lost or changed on its way");
      assertThat(received).hasSize(expectedMessages);
      assertThat(ann.isConnected()).isFalse();
      // The others learn of it, instead of waiting for a player who is gone.
      await().atMost(TIMEOUT).until(() -> host.getNodes().size() == 1);
    }
  }

  @Test
  @DisplayName("A host whose guest's message was tampered with removes that guest only")
  void tamperingOnTheWayToTheHost() throws IOException {
    try (TamperingProxy proxy = new TamperingProxy(relayUri)) {
      final WebsocketServerMessenger host = host(proxy.getUri(), lobby.hostPass("game", "host"));
      final WebsocketClientMessenger ann = join(relayUri, lobby.guestPass("game", "ann"));
      final WebsocketClientMessenger bob = join(relayUri, lobby.guestPass("game", "bob"));
      await().atMost(TIMEOUT).until(() -> host.getNodes().size() == 3);
      final List<String> errors = collectErrors(ann);
      proxy.toPlayer =
          envelope ->
              GameRelayEnvelope.TYPE_GAME.equals(envelope.type())
                  ? List.of(copy(envelope, envelope.to(), MessageFrames.toJson(frame("other"))))
                  : List.of(envelope);

      ann.send(frame("one"), ann.getServerNode());

      await().atMost(TIMEOUT).until(() -> errors.size() == 1);
      assertThat(errors).containsExactly("Removed by host");
      assertThat(host.getNodes())
          .containsExactlyInAnyOrder(host.getLocalNode(), bob.getLocalNode());
      assertThat(host.isConnected()).isTrue();
      assertThat(bob.isConnected()).isTrue();
    }
  }

  private static GameRelayEnvelope copy(
      final GameRelayEnvelope envelope, final String to, final String payload) {
    return new GameRelayEnvelope(
        envelope.gameId(), to, envelope.from(), envelope.type(), payload, envelope.signature());
  }

  private static Serializable frame(final String text) {
    return new HasEndPointImplementor(text);
  }

  private static List<String> collectMessages(final RelayMessenger messenger) {
    final List<String> messages = new CopyOnWriteArrayList<>();
    messenger.addMessageListener(
        (final Serializable message, final INode from) ->
            messages.add(
                from.getName() + ": " + ((HasEndPointImplementor) message).endPointName()));
    return messages;
  }

  private static List<String> collectErrors(final WebsocketClientMessenger messenger) {
    final List<String> errors = new CopyOnWriteArrayList<>();
    messenger.addErrorListener(cause -> errors.add(cause.getMessage()));
    return errors;
  }
}
