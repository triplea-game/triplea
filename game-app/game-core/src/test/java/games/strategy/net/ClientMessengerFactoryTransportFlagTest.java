package games.strategy.net;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import games.strategy.engine.framework.GameObjectStreamFactory;
import games.strategy.engine.framework.startup.login.ClientLogin;
import games.strategy.engine.framework.startup.mc.ClientModel;
import games.strategy.net.websocket.transport.FakeLobby;
import games.strategy.net.websocket.transport.WebsocketClientMessenger;
import games.strategy.net.websocket.transport.WebsocketServerMessenger;
import games.strategy.net.websocket.transport.WebsocketTransport;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.triplea.game.server.GameRelayServer;

/** Which messenger a joining client gets for each value of the websocket transport setting. */
class ClientMessengerFactoryTransportFlagTest extends AbstractClientSettingTestCase {

  private static final Duration TIMEOUT = Duration.ofSeconds(10);

  private GameRelayServer relay;
  private WebsocketServerMessenger host;
  private IClientMessenger client;

  @AfterEach
  void tearDown() {
    if (client != null) {
      client.shutDown();
    }
    if (host != null) {
      host.shutDown();
    }
    if (relay != null) {
      relay.stop();
    }
  }

  @Test
  void settingIsOffByDefault() {
    assertThat(ClientSetting.useWebsocketTransport.getValue().orElse(false)).isFalse();
  }

  @Test
  void settingOffBuildsSocketMessengerConnectedToSocketHost() throws Exception {
    final ServerMessenger socketHost =
        new ServerMessenger("host", 0, new GameObjectStreamFactory(null));
    try {
      socketHost.setAcceptNewConnections(true);

      client =
          ClientMessengerFactory.newClientMessenger(
              ClientModel.ClientProps.builder()
                  .host("localhost")
                  .port(socketHost.getLocalNode().getPort())
                  .name("client")
                  .build(),
              new GameObjectStreamFactory(null),
              new ClientLogin(null));

      assertThat(client).isInstanceOf(ClientMessenger.class);
      assertThat(client.getServerNode()).isEqualTo(socketHost.getLocalNode());
    } finally {
      socketHost.shutDown();
    }
  }

  @Test
  void settingOnBuildsWebsocketMessengerConnectedToHostRelay() throws Exception {
    relay = new GameRelayServer(0);
    relay.start();
    // Host joins first so the relay designates it host, exactly as ServerModel would.
    host =
        new WebsocketServerMessenger(
            GameRelayServer.createLocalhostConnectionUri(relay.getPort()),
            WebsocketTransport.GAME_ID,
            "host");

    ClientSetting.useWebsocketTransport.setValue(true);
    final ClientModel.ClientProps props =
        ClientModel.ClientProps.builder()
            .host("localhost")
            .port(relay.getPort())
            .name("client")
            .build();

    client =
        ClientMessengerFactory.newClientMessenger(props, new GameObjectStreamFactory(null), null);

    assertThat(client).isInstanceOf(WebsocketClientMessenger.class);
    await().atMost(TIMEOUT).until(client::isConnected);
    // The client agrees the host is the server node: proves it joined the same relay room.
    assertThat(client.getServerNode()).isEqualTo(host.getLocalNode());
    await().atMost(TIMEOUT).until(() -> host.getNodes().size() == 2);
  }

  @Test
  @DisplayName("Setting on: a lobby game that is not on a relay server is still joined by socket")
  void socketGameFromLobby() throws Exception {
    ClientSetting.useWebsocketTransport.setValue(true);
    final ServerMessenger socketHost =
        new ServerMessenger("host", 0, new GameObjectStreamFactory(null));
    try {
      socketHost.setAcceptNewConnections(true);

      client =
          ClientMessengerFactory.newClientMessenger(
              ClientModel.ClientProps.builder()
                  .host("localhost")
                  .port(socketHost.getLocalNode().getPort())
                  .name("client")
                  .socketGameFromLobby(true)
                  .build(),
              new GameObjectStreamFactory(null),
              new ClientLogin(null));

      assertThat(client.getServerNode()).isEqualTo(socketHost.getLocalNode());
    } finally {
      socketHost.shutDown();
    }
  }

  @Test
  @DisplayName("A game on a relay server is joined there, under the name in the pass")
  void gameOnRelayServer() throws Exception {
    final FakeLobby lobby = new FakeLobby();
    relay =
        new GameRelayServer(
            new InetSocketAddress(InetAddress.getLoopbackAddress(), 0),
            lobby.passVerifier,
            Set.of());
    relay.start();
    final URI relayUri = GameRelayServer.createLocalhostConnectionUri(relay.getPort());
    final URI lobbyUri = URI.create("http://lobby.invalid");
    host =
        new WebsocketServerMessenger(
            relayUri, lobby.relayGameToHost(relayUri, lobbyUri, "game", "host").credentials());

    client =
        ClientMessengerFactory.newClientMessenger(
            ClientModel.ClientProps.builder()
                .host("not used")
                .port(1)
                .name("not used")
                .relayGame(lobby.relayGameToJoin(relayUri, "game", "ann"))
                .build(),
            new GameObjectStreamFactory(null),
            null);

    assertThat(client.getServerNode()).isEqualTo(host.getLocalNode());
    assertThat(client.getLocalNode().getName()).isEqualTo("ann");
  }
}
