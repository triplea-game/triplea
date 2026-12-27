package games.strategy.net.websocket.transport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import games.strategy.engine.message.json.HasEndPointImplementor;
import games.strategy.net.IConnectionChangeListener;
import games.strategy.net.INode;
import java.io.IOException;
import java.io.Serializable;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.triplea.game.server.GameRelayServer;
import org.triplea.java.Interruptibles;

/** Host and players over a real relay, with a network that fails in between. */
class InterruptionTest {
  private static final Duration TIMEOUT = Duration.ofSeconds(30);

  private final FakeLobby lobby = new FakeLobby();
  private final List<RelayMessenger> messengers = new ArrayList<>();
  private GameRelayServer relay;
  private BreakableLine line;
  private boolean withPasses;

  private void startRelay(final boolean withPasses) throws IOException {
    this.withPasses = withPasses;
    final InetSocketAddress address = new InetSocketAddress(InetAddress.getLoopbackAddress(), 0);
    relay =
        withPasses
            ? new GameRelayServer(address, lobby.passVerifier, Set.of())
            : new GameRelayServer(address);
    relay.start();
    line = new BreakableLine(relayUri());
  }

  private URI relayUri() {
    return GameRelayServer.createLocalhostConnectionUri(relay.getPort());
  }

  @AfterEach
  void stopAll() throws IOException {
    messengers.forEach(RelayMessenger::shutDown);
    line.close();
    relay.stop();
  }

  private WebsocketServerMessenger host(final URI uri) throws IOException {
    final var host =
        withPasses
            ? new WebsocketServerMessenger(uri, lobby.hostPass("game", "host"))
            : new WebsocketServerMessenger(uri, "game", "host");
    messengers.add(host);
    return host;
  }

  private WebsocketClientMessenger join(final URI uri, final String name) throws IOException {
    final var player =
        withPasses
            ? new WebsocketClientMessenger(uri, lobby.guestPass("game", name))
            : new WebsocketClientMessenger(uri, "game", name);
    messengers.add(player);
    return player;
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  @DisplayName("Whoever is cut off, again and again, all messages arrive once and in order")
  void messagesArriveInSpiteOfInterruptions(final boolean hostIsCutOff) throws Exception {
    startRelay(true);
    final var host = host(hostIsCutOff ? line.getUri() : relayUri());
    final var ann = join(hostIsCutOff ? relayUri() : line.getUri(), "ann");
    await().atMost(TIMEOUT).until(() -> host.getNodes().size() == 2);
    final List<String> receivedByHost = collectMessages(host);
    final List<String> receivedByAnn = collectMessages(ann);
    final List<String> changes = collectChanges(host);
    changes.addAll(collectChanges(ann));
    final int count = 2000;
    // Some take a while to arrive, but all together are less than what the relay keeps
    final List<String> sent =
        IntStream.range(0, count)
            .mapToObj(i -> i + (i % 100 == 0 ? "x".repeat(100_000) : ""))
            .toList();

    final Thread senders =
        Thread.startVirtualThread(
            () ->
                sent.forEach(
                    text -> {
                      host.send(frame(text), null);
                      ann.send(frame(text), ann.getServerNode());
                      Interruptibles.sleep(1);
                    }));
    for (int i = 0; i < 5; i++) {
      Thread.sleep(300);
      line.breakDown();
      Thread.sleep(100);
      line.repair();
    }
    senders.join();

    await().atMost(TIMEOUT).until(() -> receivedByAnn.size() >= count);
    await().atMost(TIMEOUT).until(() -> receivedByHost.size() >= count);
    assertThat(receivedByAnn).isEqualTo(sent);
    assertThat(receivedByHost).isEqualTo(sent);
    assertThat(changes).as("nobody noticed").isEmpty();
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  @DisplayName("A longer interruption is told to everyone, and so is its end")
  void longerInterruptionIsMentioned(final boolean withPasses) throws Exception {
    startRelay(withPasses);
    final var host = host(relayUri());
    final var ann = join(line.getUri(), "ann");
    final var bob = join(relayUri(), "bob");
    await().atMost(TIMEOUT).until(() -> host.getNodes().size() == 3);
    await().atMost(TIMEOUT).until(() -> bob.currentNodes().size() == 3);
    final List<String> seenByHost = collectChanges(host);
    final List<String> seenByAnn = collectChanges(ann);
    final List<String> seenByBob = collectChanges(bob);

    line.breakDown();
    await().atMost(TIMEOUT).until(() -> seenByAnn.size() + seenByHost.size() == 2);
    assertThat(ann.isConnected()).isFalse();
    line.repair();

    await().atMost(TIMEOUT).until(() -> seenByAnn.size() + seenByHost.size() == 4);
    await().atMost(TIMEOUT).until(() -> seenByBob.size() == 2);
    assertThat(List.of(seenByHost, seenByAnn, seenByBob))
        .allSatisfy(seen -> assertThat(seen).containsExactly("ann interrupted", "ann restored"));
    assertThat(ann.isConnected()).isTrue();
  }

  @Test
  @DisplayName(
      "If the relay has given up the place, the player is told at the first new connection")
  void placeIsGone() throws Exception {
    startRelay(true);
    final var host = host(relayUri());
    final var ann = join(line.getUri(), "ann");
    await().atMost(TIMEOUT).until(() -> host.getNodes().size() == 2);
    final List<String> errors = new CopyOnWriteArrayList<>();
    ann.addErrorListener(cause -> errors.add(cause.getMessage()));

    line.breakDown();
    host.removeConnection(ann.getLocalNode());
    line.repair();

    await().atMost(TIMEOUT).until(() -> errors.size() == 1);
    assertThat(errors).containsExactly("Your connection was interrupted for too long");
  }

  @Test
  @DisplayName("Whoever leaves while cut off stops trying to come back")
  void leavingWhileCutOff() throws Exception {
    startRelay(true);
    final var host = host(relayUri());
    final var ann = join(line.getUri(), "ann");
    await().atMost(TIMEOUT).until(() -> host.getNodes().size() == 2);
    final List<String> seenByAnn = collectChanges(ann);
    ann.addErrorListener(cause -> seenByAnn.add(cause.getMessage()));

    line.breakDown();
    await().atMost(TIMEOUT).until(() -> !ann.isConnected());
    ann.shutDown();
    line.repair();
    Thread.sleep(3000);

    assertThat(ann.isConnected()).isFalse();
    assertThat(seenByAnn).isEmpty();
  }

  private static Serializable frame(final String text) {
    return new HasEndPointImplementor(text);
  }

  private static List<String> collectMessages(final RelayMessenger messenger) {
    final List<String> messages = new CopyOnWriteArrayList<>();
    messenger.addMessageListener(
        (message, from) -> messages.add(((HasEndPointImplementor) message).endPointName()));
    return messages;
  }

  private static List<String> collectChanges(final RelayMessenger messenger) {
    final List<String> changes = new CopyOnWriteArrayList<>();
    messenger.addConnectionChangeListener(
        new IConnectionChangeListener() {
          @Override
          public void connectionAdded(final INode node) {
            changes.add(node.getName() + " added");
          }

          @Override
          public void connectionRemoved(final INode node) {
            changes.add(node.getName() + " removed");
          }

          @Override
          public void connectionInterrupted(final INode node) {
            changes.add(node.getName() + " interrupted");
          }

          @Override
          public void connectionRestored(final INode node) {
            changes.add(node.getName() + " restored");
          }
        });
    return changes;
  }
}
