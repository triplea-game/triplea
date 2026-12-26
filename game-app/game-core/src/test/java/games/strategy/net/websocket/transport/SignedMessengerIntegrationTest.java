package games.strategy.net.websocket.transport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.RemoteName;
import games.strategy.net.DefaultObjectStreamFactory;
import games.strategy.net.INode;
import games.strategy.net.Messengers;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.triplea.game.server.GameRelayServer;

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
    final var messenger =
        new WebsocketServerMessenger(uri, credentials, new DefaultObjectStreamFactory());
    messengers.add(messenger);
    return messenger;
  }

  private WebsocketClientMessenger join(final URI uri, final RelayCredentials credentials)
      throws IOException {
    final var messenger =
        new WebsocketClientMessenger(uri, credentials, new DefaultObjectStreamFactory());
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

    host.send("one", ann.getLocalNode());
    host.send("two", null);
    ann.send("three", ann.getServerNode());

    await().atMost(TIMEOUT).until(() -> receivedByAnn.size() == 2 && receivedByHost.size() == 1);
    assertThat(receivedByAnn).containsExactly("host: one", "host: two");
    assertThat(receivedByHost).containsExactly("ann: three");
    assertThat(ann.getServerNode()).isEqualTo(host.getLocalNode());
    assertThat(bob.currentNodes()).isEqualTo(host.getNodes());
  }

  @Test
  @DisplayName("Remote calls work as soon as a guest has joined")
  void remoteCalls() throws IOException {
    final RemoteName name = new RemoteName("adder", IAdder.class);
    final Messengers host = new Messengers(host(relayUri, lobby.hostPass("game", "host")));
    host.registerRemote((IAdder) number -> number + 1, name);
    final Messengers ann = new Messengers(join(relayUri, lobby.guestPass("game", "ann")));

    final IAdder adder = (IAdder) ann.getRemote(name);

    assertThat(adder.addOne(1)).isEqualTo(2);
    assertThat(adder.addOne(2)).isEqualTo(3);
  }

  @Test
  @DisplayName("A large message arrives")
  void largeMessage() throws IOException {
    final WebsocketServerMessenger host = host(relayUri, lobby.hostPass("game", "host"));
    final WebsocketClientMessenger ann = join(relayUri, lobby.guestPass("game", "ann"));
    await().atMost(TIMEOUT).until(() -> host.getNodes().size() == 2);
    final List<Serializable> received = new CopyOnWriteArrayList<>();
    ann.addMessageListener((message, from) -> received.add(message));

    host.send(new byte[8 * 1024 * 1024], ann.getLocalNode());

    await().atMost(TIMEOUT).until(() -> received.size() == 1);
    assertThat((byte[]) received.get(0)).hasSize(8 * 1024 * 1024);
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
    host.send("hello", ann.getLocalNode());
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

  private static List<String> collectMessages(final RelayMessenger messenger) {
    final List<String> messages = new CopyOnWriteArrayList<>();
    messenger.addMessageListener(
        (final Serializable message, final INode from) ->
            messages.add(from.getName() + ": " + message));
    return messages;
  }

  private static List<String> collectErrors(final WebsocketClientMessenger messenger) {
    final List<String> errors = new CopyOnWriteArrayList<>();
    messenger.addErrorListener(cause -> errors.add(cause.getMessage()));
    return errors;
  }

  /** A remote that a test registers with the host. */
  public interface IAdder extends IRemote {
    @RemoteActionCode(0)
    int addOne(int number);
  }
}
