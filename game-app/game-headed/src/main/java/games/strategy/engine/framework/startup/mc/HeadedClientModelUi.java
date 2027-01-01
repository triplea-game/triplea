package games.strategy.engine.framework.startup.mc;

import games.strategy.engine.chat.ChatPanel;
import games.strategy.engine.framework.GameRunner;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.IGame;
import games.strategy.engine.framework.map.download.DownloadMapsWindow;
import games.strategy.engine.framework.startup.ui.ClientOptions;
import games.strategy.engine.framework.startup.ui.panels.main.game.selector.GameFileSelector;
import games.strategy.engine.framework.ui.background.WaitWindow;
import games.strategy.triplea.UrlConstants;
import java.awt.Component;
import java.awt.Frame;
import java.io.IOException;
import java.util.Optional;
import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;
import lombok.extern.slf4j.Slf4j;
import org.triplea.game.chat.ChatModel;
import org.triplea.java.Interruptibles;
import org.triplea.swing.DialogBuilder;
import org.triplea.swing.EventThreadJOptionPane;
import org.triplea.swing.EventThreadJOptionPane.ConfirmDialogType;
import org.triplea.swing.SwingAction;
import org.triplea.swing.SwingComponents;
import org.triplea.util.ExitStatus;

/** Swing implementation of {@link ClientModelUi}. */
@Slf4j
public class HeadedClientModelUi implements ClientModelUi {
  private final Component parent;
  private final Frame ui;
  private final Runnable showSelectType;
  private final WaitWindow gameLoadingWindow;

  public HeadedClientModelUi(final Component parent, final Runnable showSelectType) {
    this.parent = parent;
    this.ui = JOptionPane.getFrameForComponent(parent);
    this.showSelectType = showSelectType;
    final Interruptibles.Result<WaitWindow> window =
        Interruptibles.awaitResult(() -> SwingAction.invokeAndWaitResult(WaitWindow::new));
    if (!window.completed) {
      throw new IllegalStateException("Error while creating WaitWindow");
    }
    gameLoadingWindow =
        window.result.orElseThrow(
            () -> new IllegalStateException("Constructor did not return instance"));
  }

  @Override
  public Optional<ClientModel.ClientProps> promptForClientProps(final String defaultPlayerName) {
    final Interruptibles.Result<ClientModel.ClientProps> result =
        Interruptibles.awaitResult(
            () ->
                SwingAction.invokeAndWaitResult(
                    () -> {
                      final ClientOptions options =
                          new ClientOptions(ui, defaultPlayerName, GameRunner.PORT, "127.0.0.1");
                      options.setLocationRelativeTo(ui);
                      options.setVisible(true);
                      options.dispose();
                      if (!options.getOkPressed()) {
                        return null;
                      }
                      return ClientModel.ClientProps.builder()
                          .host(options.getAddress())
                          .name(options.getName())
                          .port(options.getPort())
                          .build();
                    }));
    if (!result.completed) {
      throw new IllegalStateException("Error during component creation of ClientOptions.");
    }
    return result.result;
  }

  @Override
  public String promptForPassword() {
    return Interruptibles.awaitResult(
            () ->
                SwingAction.invokeAndWaitResult(
                    () -> {
                      final JPasswordField passwordField = new JPasswordField();
                      passwordField.setColumns(15);
                      final JOptionPane optionPane =
                          new JOptionPane(
                              passwordField,
                              JOptionPane.QUESTION_MESSAGE,
                              JOptionPane.DEFAULT_OPTION) {
                            private static final long serialVersionUID = -6461902648509091914L;

                            @Override
                            public void selectInitialValue() {
                              super.selectInitialValue();
                              passwordField.requestFocusInWindow();
                            }
                          };
                      optionPane
                          .createDialog(ui, I18n.text("setup.ClientLogin.enterPassword"))
                          .setVisible(true);
                      return new String(passwordField.getPassword());
                    }))
        .result
        .orElse("");
  }

  @Override
  public void showAlreadyLoggedIn(final String assignedName) {
    DialogBuilder.builder()
        .parent(null)
        .title(I18n.text("setup.ClientQuarantineConversation.alreadyLoggedIn.title"))
        .infoMessage(I18n.text("setup.ClientQuarantineConversation.alreadyLoggedIn", assignedName))
        .showDialog();
  }

  @Override
  public void showInvalidPort(final int port) {
    EventThreadJOptionPane.showMessageDialog(
        ui,
        I18n.text("setup.Common.invalidPort", port),
        I18n.text("common.error"),
        JOptionPane.ERROR_MESSAGE);
  }

  @Override
  public void showLoginFailed(final String message) {
    EventThreadJOptionPane.showMessageDialog(ui, message);
  }

  @Override
  public void showConnectionError(final String errorMessage) {
    SwingComponents.showError(
        parent,
        I18n.text("setup.ClientModel.cannotConnect.title"),
        I18n.text("setup.ClientModel.cannotConnect", errorMessage, UrlConstants.USER_GUIDE));
  }

  @Override
  public void showCannotJoinGame(final String reason) {
    SwingUtilities.invokeLater(
        () -> {
          showSelectType.run();
          EventThreadJOptionPane.showMessageDialog(
              ui, I18n.text("setup.ClientModel.cannotJoin", reason));
        });
  }

  @Override
  public void showConnectionLost(final String reason) {
    EventThreadJOptionPane.showMessageDialog(
        ui,
        (reason.isEmpty()
                ? I18n.text("setup.ClientModel.connectionLost")
                : I18n.text("setup.ClientModel.connectionLost.reason", reason))
            + "\n\n"
            + I18n.text(
                "setup.ClientModel.connectionLost.saveCopy",
                I18n.text("setup.ClientModel.playOnFromCopy")),
        I18n.text("setup.ClientModel.connectionLost.title"),
        JOptionPane.ERROR_MESSAGE);
  }

  @Override
  public boolean askToGoOnWithNextHost(
      final String lostHost, final String nextHost, final boolean isLocalPlayer) {
    return EventThreadJOptionPane.showConfirmDialog(
        // Not 'ui', which is hidden while a game is on
        null,
        (isLocalPlayer
                ? I18n.text("setup.ClientModel.nextHost.you", lostHost)
                : I18n.text("setup.ClientModel.nextHost.other", lostHost, nextHost))
            + "\n\n"
            + I18n.text("setup.ClientModel.playOnFromCopy"),
        I18n.text("setup.ClientModel.nextHost.title"),
        ConfirmDialogType.YES_NO);
  }

  @Override
  public void offerToSave(final IGame endedGame) {
    SwingUtilities.invokeLater(
        () -> {
          final boolean isSaveWanted =
              EventThreadJOptionPane.showConfirmDialog(
                  // Not 'ui': the start of the next game hides that, and its dialogs with it
                  null,
                  I18n.text(
                      "setup.ClientModel.hostEndedGame",
                      I18n.text("setup.ClientModel.playOnFromCopy")),
                  I18n.text("setup.ClientModel.hostEndedGame.title"),
                  ConfirmDialogType.YES_NO);
          if (isSaveWanted && !trySave(endedGame)) {
            offerToSave(endedGame);
          }
        });
  }

  private static boolean trySave(final IGame game) {
    try {
      return GameFileSelector.saveGame(null, game);
    } catch (final IOException | RuntimeException e) {
      log.info("Could not save the game", e);
      EventThreadJOptionPane.showMessageDialog(
          null,
          I18n.text("setup.ClientModel.cannotSave", e.getMessage()),
          I18n.text("common.error"),
          JOptionPane.ERROR_MESSAGE);
      return false;
    }
  }

  @Override
  public void offerMapDownload(final String mapName, final Runnable whenInstalled) {
    SwingComponents.promptUser(
        I18n.text("actions.UiContext.downloadMapTitle"),
        I18n.text("actions.UiContext.downloadMap", mapName),
        () -> DownloadMapsWindow.downloadAndRun(mapName, whenInstalled));
  }

  @Override
  public void showHostBotWelcome(final ChatModel chat) {
    if (chat instanceof ChatPanel chatPanel) {
      chatPanel.getChatMessagePanel().addServerMessage(I18n.text("setup.ClientModel.botWelcome"));
    }
  }

  @Override
  public void showGameLoading() {
    SwingUtilities.invokeLater(
        () -> {
          gameLoadingWindow.setVisible(true);
          gameLoadingWindow.setLocationRelativeTo(ui);
        });
  }

  @Override
  public void hideGameLoading() {
    gameLoadingWindow.doneWait();
  }

  @Override
  public void hideMainFrame() {
    SwingUtilities.invokeLater(() -> ui.setVisible(false));
  }

  @Override
  public void endProgram() {
    ExitStatus.SUCCESS.exit();
  }
}
