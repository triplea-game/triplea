package games.strategy.engine.lobby.client.ui.action;

import games.strategy.engine.framework.I18n;
import games.strategy.engine.lobby.client.ui.action.ActionDurationDialog.ActionName;
import javax.annotation.Nonnull;
import javax.swing.Action;
import javax.swing.JFrame;
import lombok.Builder;
import org.triplea.domain.data.PlayerChatId;
import org.triplea.http.client.lobby.moderator.BanPlayerRequest;
import org.triplea.http.client.web.socket.client.connections.PlayerToLobbyConnection;
import org.triplea.swing.SwingAction;
import org.triplea.swing.SwingComponents;

/** Shows a pop-up for moderators confirming a player ban and for how long. */
@Builder
public class BanPlayerModeratorAction {
  @Nonnull private final PlayerToLobbyConnection playerToLobbyConnection;
  @Nonnull private final JFrame parent;
  @Nonnull private final PlayerChatId playerChatIdToBan;
  @Nonnull private final String playerName;

  public Action toSwingAction() {
    return SwingAction.of(
        I18n.text("lobby.BanPlayerModeratorAction.name"),
        e ->
            ActionDurationDialog.builder()
                .parent(parent)
                .actionName(ActionName.BAN)
                .build()
                .prompt()
                .ifPresent(this::banAction));
  }

  private void banAction(final ActionDuration timespan) {
    SwingComponents.promptUser(
        I18n.text("lobby.BanPlayerModeratorAction.confirm.title"),
        I18n.text("lobby.BanPlayerModeratorAction.confirm.message", playerName, timespan),
        () -> {
          playerToLobbyConnection.banPlayer(
              BanPlayerRequest.builder()
                  .playerChatId(playerChatIdToBan.getValue())
                  .banMinutes(timespan.toMinutes())
                  .build());

          SwingComponents.showDialog(
              parent,
              I18n.text("lobby.BanPlayerModeratorAction.banned.title", playerName),
              I18n.text("lobby.BanPlayerModeratorAction.banned.message", playerName, timespan));
        });
  }
}
