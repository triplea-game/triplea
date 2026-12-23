package games.strategy.triplea.ui.menubar;

import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.system.SystemProperties;
import games.strategy.engine.lobby.client.login.ChangeEmailPanel;
import games.strategy.engine.lobby.client.login.ChangePasswordPanel;
import games.strategy.engine.lobby.client.login.LoginResult;
import games.strategy.engine.lobby.client.ui.LobbyFrame;
import games.strategy.engine.lobby.moderator.toolbox.ToolBoxWindow;
import games.strategy.triplea.UrlConstants;
import games.strategy.triplea.settings.BooleanClientSettingPersistence;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.ui.MacOsIntegration;
import javax.swing.JMenuBar;
import org.triplea.domain.data.SystemIdLoader;
import org.triplea.http.client.ClientIdentifiers;
import org.triplea.http.client.maps.admin.MapTagAdminClient;
import org.triplea.http.client.maps.listing.MapsClient;
import org.triplea.http.client.web.socket.client.connections.PlayerToLobbyConnection;
import org.triplea.sound.SoundOptions;
import org.triplea.swing.JMenuBuilder;
import org.triplea.swing.JMenuItemCheckBoxBuilder;
import org.triplea.swing.SwingComponents;
import org.triplea.swing.key.binding.KeyCode;

/** The lobby client menu bar. */
public final class LobbyMenu extends JMenuBar {
  private static final long serialVersionUID = 4980621864542042057L;

  private final LobbyFrame lobbyFrame;

  public LobbyMenu(
      LobbyFrame frame, LoginResult loginResult, PlayerToLobbyConnection playerToLobbyConnection) {
    lobbyFrame = frame;
    // file only has one value, and on mac it is in the apple menu
    if (!SystemProperties.isMac()) {
      add(
          new JMenuBuilder(I18n.text("game.LobbyMenu.file"), KeyCode.F)
              .addMenuItem(I18n.text("game.LobbyMenu.exit"), KeyCode.X, lobbyFrame::shutdown)
              .build());
    } else {
      MacOsIntegration.setQuitHandler(lobbyFrame);
    }

    if (!loginResult.isAnonymousLogin()) {
      add(
          new JMenuBuilder(I18n.text("game.LobbyMenu.account"), KeyCode.A)
              .addMenuItem(
                  I18n.text("game.LobbyMenu.updateEmail"),
                  KeyCode.E,
                  () -> ChangeEmailPanel.promptUserForNewEmail(frame, playerToLobbyConnection))
              .addMenuItem(
                  I18n.text("game.LobbyMenu.updatePassword"),
                  KeyCode.P,
                  () ->
                      ChangePasswordPanel.doPasswordChange(
                          frame,
                          playerToLobbyConnection,
                          ChangePasswordPanel.AllowCancelMode.SHOW_CANCEL_BUTTON))
              .build());
    }

    if (loginResult.isModerator()) {
      ClientIdentifiers clientIdentifiers =
          ClientIdentifiers.builder()
              .systemId(SystemIdLoader.load().getValue())
              .apiKey(loginResult.getApiKey().getValue())
              .build();
      add(
          new JMenuBuilder(I18n.text("game.LobbyMenu.admin"), KeyCode.M)
              .addMenuItem(
                  I18n.text("game.LobbyMenu.openToolbox"),
                  KeyCode.T,
                  () ->
                      ToolBoxWindow.showWindow(
                          lobbyFrame,
                          playerToLobbyConnection.getHttpModeratorToolboxClient(),
                          MapsClient.newClient(
                              ClientSetting.lobbyUri.getValueOrThrow(), clientIdentifiers),
                          MapTagAdminClient.newClient(
                              ClientSetting.lobbyUri.getValueOrThrow(), clientIdentifiers)))
              .build());
    }

    add(
        new JMenuBuilder(I18n.text("game.LobbyMenu.settings"), KeyCode.S)
            .addMenuItem(SoundOptions.buildGlobalSoundSwitchMenuItem())
            .addMenuItem(SoundOptions.buildSoundOptionsMenuItem())
            .addMenuItem(
                new JMenuItemCheckBoxBuilder(I18n.text("game.LobbyMenu.showChatTimes"), KeyCode.C)
                    .bindSetting(
                        new BooleanClientSettingPersistence(ClientSetting.showChatTimeSettings))
                    .build())
            .build());

    add(
        new JMenuBuilder(I18n.text("game.LobbyMenu.help"), KeyCode.H)
            .addMenuItem(
                I18n.text("game.LobbyMenu.userGuide"),
                KeyCode.U,
                () ->
                    SwingComponents.newOpenUrlConfirmationDialog(
                        lobbyFrame, UrlConstants.USER_GUIDE))
            .addMenuItem(
                I18n.text("game.LobbyMenu.viewForums"),
                KeyCode.F,
                () ->
                    SwingComponents.newOpenUrlConfirmationDialog(
                        lobbyFrame, UrlConstants.TRIPLEA_FORUM))
            .addMenuItem(
                I18n.text("game.LobbyMenu.sendBugReport"),
                KeyCode.B,
                () ->
                    SwingComponents.newOpenUrlConfirmationDialog(
                        lobbyFrame, UrlConstants.GITHUB_ISSUES))
            .build());
  }
}
