package org.triplea.http.client.lobby;

import java.net.URI;
import lombok.Getter;
import org.triplea.domain.data.ApiKey;
import org.triplea.http.client.lobby.game.lobby.watcher.GameListingClient;
import org.triplea.http.client.lobby.game.relay.RelayGameClient;
import org.triplea.http.client.lobby.moderator.ModeratorLobbyClient;
import org.triplea.http.client.lobby.moderator.toolbox.ModeratorToolboxClient;
import org.triplea.http.client.lobby.player.PlayerLobbyActionsClient;
import org.triplea.http.client.lobby.user.account.UserAccountClient;
import org.triplea.http.client.remote.actions.RemoteActionsClient;

/** Holder class for the various http clients that access lobby resources. */
@Getter
public class HttpLobbyClient {
  private final URI lobbyUri;
  private final ApiKey apiKey;

  private final ModeratorToolboxClient moderatorToolboxClient;
  private final ModeratorLobbyClient moderatorLobbyClient;
  private final UserAccountClient userAccountClient;
  private final RemoteActionsClient remoteActionsClient;
  private final PlayerLobbyActionsClient playerLobbyActionsClient;
  private final RelayGameClient relayGameClient;

  public HttpLobbyClient(final URI lobbyUri, final ApiKey apiKey) {
    this.lobbyUri = lobbyUri;
    this.apiKey = apiKey;

    moderatorToolboxClient = ModeratorToolboxClient.newClient(lobbyUri, apiKey);
    moderatorLobbyClient = ModeratorLobbyClient.newClient(lobbyUri, apiKey);
    userAccountClient = UserAccountClient.newClient(lobbyUri, apiKey);
    remoteActionsClient = RemoteActionsClient.newClient(lobbyUri, apiKey);
    playerLobbyActionsClient = PlayerLobbyActionsClient.newClient(lobbyUri, apiKey);
    relayGameClient = RelayGameClient.newClient(lobbyUri, apiKey);
  }

  public GameListingClient newGameListingClient() {
    return GameListingClient.newClient(lobbyUri, apiKey);
  }

  public static HttpLobbyClient newClient(final URI lobbyUri, final ApiKey apiKey) {
    return new HttpLobbyClient(lobbyUri, apiKey);
  }
}
