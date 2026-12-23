package games.strategy.net.websocket.transport;

import games.strategy.net.IClientMessenger;
import games.strategy.net.IObjectStreamFactory;
import java.io.IOException;
import java.net.URI;

/** Joins a game that a {@link WebsocketServerMessenger} hosts on the same relay. */
public class WebsocketClientMessenger extends RelayMessenger implements IClientMessenger {

  public WebsocketClientMessenger(
      final URI relayUri,
      final String gameId,
      final String playerName,
      final IObjectStreamFactory objectStreamFactory)
      throws IOException {
    super(relayUri, gameId, playerName, objectStreamFactory);
  }

  @Override
  public boolean isServer() {
    return false;
  }
}
