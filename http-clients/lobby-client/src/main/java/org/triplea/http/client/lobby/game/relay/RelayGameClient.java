package org.triplea.http.client.lobby.game.relay;

import feign.RequestLine;
import java.net.URI;
import org.triplea.domain.data.ApiKey;
import org.triplea.http.client.HttpClient;
import org.triplea.http.client.ServerPaths;
import org.triplea.http.client.lobby.AuthenticationHeaders;

/** Hosts and joins games on relay servers, by asking the lobby for a place in them. */
public interface RelayGameClient {

  /**
   * @param apiKey The player's login to reserve or join a game; the key that came with the
   *     reservation to post it.
   */
  static RelayGameClient newClient(final URI lobbyUri, final ApiKey apiKey) {
    return HttpClient.newClient(
        RelayGameClient.class, lobbyUri, new AuthenticationHeaders(apiKey).createHeaders());
  }

  @RequestLine("POST " + ServerPaths.RELAY_GAME_RESERVE_PATH)
  RelayGameReservationResponse reserveGame(RelayGameReservationRequest request);

  /**
   * Lists a reserved game in the lobby.
   *
   * @return False if the reservation has lapsed.
   */
  @RequestLine("POST " + ServerPaths.RELAY_GAME_POST_PATH)
  boolean postGame(RelayGamePostingRequest request);

  @RequestLine("POST " + ServerPaths.RELAY_GAME_JOIN_PATH)
  RelayGameJoinResponse joinGame(RelayGameJoinRequest request);
}
