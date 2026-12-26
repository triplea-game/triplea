package games.strategy.engine.lobby.client.ui.action;

import games.strategy.engine.framework.I18n;
import games.strategy.engine.lobby.client.ui.action.ActionDurationDialog.ActionName;
import java.util.List;
import javax.annotation.Nonnull;
import javax.swing.Action;
import javax.swing.JFrame;
import lombok.Builder;
import org.triplea.domain.data.PlayerChatId;
import org.triplea.http.client.web.socket.client.connections.PlayerToLobbyConnection;
import org.triplea.swing.SwingAction;
import org.triplea.swing.SwingComponents;

/**
 * Right click menu available to moderators to mute a player. The menu opens a time duration prompt,
 * after moderator selects a number of minutes to mute a player then the player is muted.
 */
@Builder
public class MutePlayerAction {
  @Nonnull private final JFrame parent;
  @Nonnull private final PlayerToLobbyConnection playerToLobbyConnection;
  @Nonnull private final PlayerChatId playerChatId;
  @Nonnull private final String playerName;

  public Action toSwingAction() {
    return SwingAction.of(I18n.text("lobby.MutePlayerAction.name"), this::runMuteAction);
  }

  private void runMuteAction() {
    ActionDurationDialog.builder()
        .parent(parent)
        .actionName(ActionName.MUTE)
        .maxDuration(60)
        .timeUnits(List.of(ActionTimeUnit.MINUTES))
        .build()
        .prompt()
        .ifPresent(this::confirmMuteAndApply);
  }

  private void confirmMuteAndApply(final ActionDuration actionDuration) {
    SwingComponents.promptUser(
        I18n.text("lobby.MutePlayerAction.confirm.title"),
        I18n.text("lobby.MutePlayerAction.confirm.message", playerName, actionDuration),
        () -> playerToLobbyConnection.mutePlayer(playerChatId, actionDuration.toMinutes()));
  }
}
