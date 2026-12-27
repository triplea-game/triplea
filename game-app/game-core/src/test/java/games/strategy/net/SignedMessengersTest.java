package games.strategy.net;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.net.websocket.transport.FakeLobby;
import games.strategy.net.websocket.transport.WebsocketClientMessenger;
import games.strategy.net.websocket.transport.WebsocketServerMessenger;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.triplea.game.server.GameRelayServer;

/** Signed messages, over a relay server where players join with passes. */
class SignedMessengersTest extends WebsocketMessengersTest {
  private static final FakeLobby lobby = new FakeLobby();
  private static final GameRelayServer relayWithPasses =
      new GameRelayServer(
          new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), lobby.passVerifier, Set.of());
  private static URI relayWithPassesUri;

  @BeforeAll
  static void startRelayWithPasses() throws Exception {
    relayWithPasses.start();
    relayWithPassesUri = GameRelayServer.createLocalhostConnectionUri(relayWithPasses.getPort());
  }

  @AfterAll
  static void stopRelayWithPasses() {
    relayWithPasses.stop();
  }

  @Override
  IServerMessenger newServerMessenger() throws Exception {
    return new WebsocketServerMessenger(relayWithPassesUri, lobby.hostPass(gameId, "host"));
  }

  @Override
  IClientMessenger newClientMessenger(final String name) throws Exception {
    return new WebsocketClientMessenger(relayWithPassesUri, lobby.guestPass(gameId, name));
  }

  @Test
  void requestWorksAsSoonAsAGuestHasJoined() throws Exception {
    server.registerRemote((TestRemote) text -> text + " world", REMOTE);

    final Messengers late = new Messengers(newClientMessenger("late"));

    assertThat(ask(late, "hello")).isEqualTo("hello world");
    late.shutDown();
  }
}
