package org.triplea.http.client.lobby.moderator;

import feign.RequestLine;
import java.net.URI;
import org.triplea.domain.data.ApiKey;
import org.triplea.http.client.HttpClient;
import org.triplea.http.client.ServerPaths;
import org.triplea.http.client.lobby.AuthenticationHeaders;

/** Provides access to moderator lobby commands, such as recording infractions. */
public interface ModeratorLobbyClient {

  static ModeratorLobbyClient newClient(final URI lobbyUri, final ApiKey apiKey) {
    return HttpClient.newClient(
        ModeratorLobbyClient.class, lobbyUri, new AuthenticationHeaders(apiKey).createHeaders());
  }

  @RequestLine("POST " + ServerPaths.RECORD_INFRACTION_PATH)
  void recordInfraction(RecordInfractionRequest recordInfractionRequest);

  /** Makes all game hosts drop the player, without a ban. */
  @RequestLine("POST " + ServerPaths.REMOVE_FROM_GAMES_PATH)
  void removeFromGames(String playerChatId);

  @RequestLine("POST " + ServerPaths.DISCONNECT_PLAYER_PATH)
  void disconnectPlayer(String value);
}
