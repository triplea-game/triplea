package games.strategy.engine.lobby.client.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import javax.annotation.Nullable;
import org.junit.jupiter.api.Test;
import org.triplea.http.client.lobby.game.lobby.watcher.LobbyGame;
import org.triplea.http.client.lobby.game.lobby.watcher.LobbyGameListing;
import org.triplea.http.client.web.socket.client.connections.PlayerToLobbyConnection;

class LobbyGameListingModelTest {
  private final LobbyGameListingModel model =
      new LobbyGameListingModel(mock(PlayerToLobbyConnection.class));

  @Test
  void findsTheRelayGameOfTheNextHost() {
    list("1", "ann", "World War II", null);
    list("2", "ann", "Other", true);
    list("3", "bob", "World War II", true);
    assertThat(model.findRelayGame("ann", "World War II")).isEmpty();

    list("4", "ann", "World War II", true);

    assertThat(model.findRelayGame("ann", "World War II"))
        .map(LobbyGameListing::getGameId)
        .contains("4");
  }

  private void list(
      final String id, final String host, final String gameName, @Nullable final Boolean relayed) {
    model
        .getLobbyGameBroadcaster()
        .gameUpdated(
            LobbyGameListing.builder()
                .gameId(id)
                .lobbyGame(
                    new LobbyGame(
                        "127.0.0.1",
                        1,
                        host,
                        gameName,
                        1,
                        1,
                        0L,
                        false,
                        "Launching",
                        "",
                        null,
                        relayed))
                .build());
  }
}
