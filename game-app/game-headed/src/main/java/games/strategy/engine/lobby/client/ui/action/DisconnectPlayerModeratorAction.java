package games.strategy.engine.lobby.client.ui.action;

import games.strategy.engine.framework.I18n;
import javax.annotation.Nonnull;
import javax.swing.Action;
import javax.swing.JFrame;
import lombok.Builder;
import org.triplea.domain.data.PlayerChatId;
import org.triplea.domain.data.UserName;
import org.triplea.http.client.web.socket.client.connections.PlayerToLobbyConnection;
import org.triplea.swing.SwingAction;

@Builder
public class DisconnectPlayerModeratorAction {
  @Nonnull private final JFrame parent;
  @Nonnull private final PlayerToLobbyConnection playerToLobbyConnection;
  @Nonnull private final UserName userName;
  @Nonnull private final PlayerChatId playerChatId;

  public Action toSwingAction() {
    return SwingAction.of(
        I18n.text("lobby.DisconnectPlayerModeratorAction.name", userName),
        e -> {
          if (new ActionConfirmation(parent)
              .confirm(I18n.text("lobby.DisconnectPlayerModeratorAction.confirm", userName))) {
            playerToLobbyConnection.disconnectPlayer(playerChatId);
          }
        });
  }
}
