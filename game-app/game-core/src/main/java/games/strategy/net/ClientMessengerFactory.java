package games.strategy.net;

import com.google.common.net.HostAndPort;
import games.strategy.engine.framework.relay.RelayGame;
import games.strategy.engine.framework.startup.login.ClientLogin;
import games.strategy.engine.framework.startup.mc.ClientModel;
import games.strategy.net.websocket.transport.WebsocketClientMessenger;
import games.strategy.net.websocket.transport.WebsocketTransport;
import games.strategy.triplea.settings.ClientSetting;
import java.io.IOException;
import java.net.URI;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.triplea.domain.data.SystemIdLoader;

/** Factory class for implementations of {@link IClientMessenger}. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
@Slf4j
public final class ClientMessengerFactory {

  /** Creates a client messenger suitable for connecting to a hosted game server. */
  public static IClientMessenger newClientMessenger(
      final ClientModel.ClientProps props,
      final IObjectStreamFactory objectStreamFactory,
      final ClientLogin clientLogin)
      throws IOException {
    final RelayGame relayGame = props.getRelayGame();
    if (relayGame != null) {
      log.info("Joining a game on the relay server {}", relayGame.relayUri());
      return new WebsocketClientMessenger(relayGame.relayUri(), relayGame.credentials());
    }
    if (!props.isSocketGameFromLobby()
        && ClientSetting.useWebsocketTransport.getValue().orElse(false)) {
      final URI relayUri =
          URI.create("ws://" + HostAndPort.fromParts(props.getHost(), props.getPort()));
      log.info("Connecting to relay: {}", relayUri);
      return new WebsocketClientMessenger(relayUri, WebsocketTransport.GAME_ID, props.getName());
    }
    log.info(String.format("Connecting to bot: %s:%s", props.getHost(), props.getPort()));
    return new ClientMessenger(
        props.getHost(),
        props.getPort(),
        props.getName(),
        SystemIdLoader.load(),
        objectStreamFactory,
        clientLogin);
  }
}
