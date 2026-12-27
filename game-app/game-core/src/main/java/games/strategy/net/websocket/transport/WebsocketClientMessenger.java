package games.strategy.net.websocket.transport;

import games.strategy.net.IClientMessenger;
import java.io.IOException;
import java.net.URI;

/** Joins a game that a {@link WebsocketServerMessenger} hosts on the same relay. */
public class WebsocketClientMessenger extends RelayMessenger implements IClientMessenger {

  public WebsocketClientMessenger(final URI relayUri, final String gameId, final String playerName)
      throws IOException {
    super(relayUri, gameId, playerName);
  }

  /** Joins a game on a relay server, with a guest's pass from the lobby. */
  public WebsocketClientMessenger(final URI relayUri, final RelayCredentials credentials)
      throws IOException {
    super(relayUri, credentials);
  }

  @Override
  public boolean isServer() {
    return false;
  }
}
