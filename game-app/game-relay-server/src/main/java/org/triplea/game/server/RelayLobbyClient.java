package org.triplea.game.server;

import feign.RequestLine;
import java.net.URI;
import java.util.Map;
import org.triplea.http.client.HttpClient;
import org.triplea.http.client.ServerPaths;
import org.triplea.http.client.lobby.game.relay.RelayKeepAlive;

/** The lobby's endpoint for relay servers. */
interface RelayLobbyClient {
  static RelayLobbyClient newClient(final URI lobbyUri, final Map<String, String> headers) {
    return HttpClient.newClient(RelayLobbyClient.class, lobbyUri, headers);
  }

  @RequestLine("POST " + ServerPaths.RELAY_KEEP_ALIVE_PATH)
  void sendKeepAlive(RelayKeepAlive relayKeepAlive);
}
