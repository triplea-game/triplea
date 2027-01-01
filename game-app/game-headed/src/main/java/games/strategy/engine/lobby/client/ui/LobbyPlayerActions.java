package games.strategy.engine.lobby.client.ui;

import games.strategy.engine.framework.I18n;
import games.strategy.engine.lobby.client.login.LoginResult;
import games.strategy.engine.lobby.client.ui.action.DisconnectPlayerModeratorAction;
import games.strategy.engine.lobby.client.ui.action.RecordInfractionAction;
import games.strategy.engine.lobby.client.ui.action.player.info.ShowPlayerInformationAction;
import java.util.List;
import javax.swing.Action;
import javax.swing.JFrame;
import org.triplea.domain.data.PlayerChatId;
import org.triplea.domain.data.UserName;
import org.triplea.http.client.lobby.web.socket.messages.envelopes.chat.ChatParticipant;
import org.triplea.http.client.web.socket.client.connections.PlayerToLobbyConnection;
import org.triplea.swing.SwingAction;
import org.triplea.swing.SwingComponents;

/** Builds the right-click action list for a player entry in the lobby chat panel. */
class LobbyPlayerActions {

  private LobbyPlayerActions() {}

  static List<Action> buildFor(
      final JFrame parentWindow,
      final LoginResult loginResult,
      final ChatParticipant clickedOn,
      final PlayerToLobbyConnection playerToLobbyConnection) {
    if (clickedOn.getUserName().equals(loginResult.getUsername())) {
      return List.of();
    }

    final var showPlayerInformationAction =
        ShowPlayerInformationAction.builder()
            .parent(parentWindow)
            .playerChatId(PlayerChatId.of(clickedOn.getPlayerChatId()))
            .playerName(UserName.of(clickedOn.getUserName()))
            .playerToLobbyConnection(playerToLobbyConnection)
            .build()
            .toSwingAction();

    if (!loginResult.isModerator()) {
      return List.of(showPlayerInformationAction);
    }
    return List.of(
        showPlayerInformationAction,
        RecordInfractionAction.builder()
            .parent(parentWindow)
            .playerName(clickedOn.getUserName())
            .playerLookup(
                () ->
                    playerToLobbyConnection.fetchPlayerInformation(
                        PlayerChatId.of(clickedOn.getPlayerChatId())))
            .playerIdentifier(request -> request.playerChatId(clickedOn.getPlayerChatId()))
            .requestSender(playerToLobbyConnection::recordInfraction)
            .build()
            .toSwingAction(),
        DisconnectPlayerModeratorAction.builder()
            .parent(parentWindow)
            .playerToLobbyConnection(playerToLobbyConnection)
            .playerChatId(PlayerChatId.of(clickedOn.getPlayerChatId()))
            .userName(UserName.of(clickedOn.getUserName()))
            .build()
            .toSwingAction(),
        SwingAction.of(
            I18n.text("lobby.LobbyPlayerActions.removeFromGames"),
            () ->
                SwingComponents.promptUser(
                    I18n.text("lobby.LobbyPlayerActions.removeFromGames"),
                    I18n.text(
                        "lobby.LobbyPlayerActions.removeFromGames.confirm",
                        clickedOn.getUserName()),
                    () ->
                        playerToLobbyConnection.removeFromGames(
                            PlayerChatId.of(clickedOn.getPlayerChatId())))));
  }
}
