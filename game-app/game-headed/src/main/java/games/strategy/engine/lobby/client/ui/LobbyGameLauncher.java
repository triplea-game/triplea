package games.strategy.engine.lobby.client.ui;

import feign.FeignException;
import games.strategy.engine.auto.update.EngineVersionCheck;
import games.strategy.engine.framework.GameProcess;
import games.strategy.engine.framework.GameRunner;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.relay.RelayPassRequester;
import games.strategy.engine.framework.startup.ui.ServerOptions;
import games.strategy.engine.framework.ui.background.BackgroundTaskRunner;
import games.strategy.net.NetworkVersion;
import games.strategy.triplea.settings.ClientSetting;
import java.awt.Component;
import java.awt.Frame;
import java.util.Optional;
import java.util.function.Supplier;
import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.triplea.domain.data.UserName;
import org.triplea.http.client.lobby.game.lobby.watcher.LobbyGameListing;
import org.triplea.lobby.common.GameDescription;

/**
 * Hosts and joins games for the player of a lobby window, each in a process of its own.
 *
 * <p>With the websocket transport setting on, a game is hosted on a relay server if one has room.
 * The player is not told. Which way to join a game is up to its listing, not to the setting,
 * because its host may have it set to something else.
 */
@Slf4j
@AllArgsConstructor
class LobbyGameLauncher {
  private final Component parent;
  private final UserName playerName;
  private final RelayPassRequester passRequester;

  void hostGame() {
    final Frame frame = JOptionPane.getFrameForComponent(parent);
    final ServerOptions options = new ServerOptions(frame, playerName, GameRunner.PORT, true);
    options.setNameEditable(false);
    options.setLocationRelativeTo(frame);
    options.setVisible(true);
    if (!options.getOkPressed()) {
      return;
    }
    if (useRelayServers()) {
      hostOnRelayServer(options);
    } else {
      hostOnThisComputer(options);
    }
  }

  private static boolean useRelayServers() {
    return ClientSetting.useWebsocketTransport.getValue().orElse(false);
  }

  private void hostOnRelayServer(final ServerOptions options) {
    final char[] password = options.getPassword();
    askLobby(() -> passRequester.reserveGame(password == null ? null : new String(password)))
        .ifPresent(
            reservation -> {
              switch (reservation.result()) {
                case RESERVED ->
                    GameProcess.hostRelayGame(reservation.game(), options.getComments());
                case NO_RELAY_AVAILABLE -> hostOnThisComputer(options);
                case TOO_MANY_GAMES ->
                    showProblem(I18n.text("lobby.LobbyGameLauncher.tooManyGames"));
              }
            });
  }

  private static void hostOnThisComputer(final ServerOptions options) {
    GameProcess.hostGame(
        options.getPort(),
        options.getName(),
        options.getComments(),
        options.getPassword(),
        ClientSetting.lobbyUri.getValueOrThrow());
  }

  void joinGame(final LobbyGameListing game) {
    final GameDescription description = GameDescription.fromLobbyGame(game.getLobbyGame());
    if (description.getNetworkVersion() > NetworkVersion.CURRENT) {
      EngineVersionCheck.offerNeededUpdate(parent, I18n.text("setup.ClientModel.hostIsNewer"));
      return;
    }
    if (description.getStatus() == GameDescription.GameStatus.LAUNCHING) {
      // GameProcess.joinGame silently no-ops on a launching game; tell the user why so they
      // don't re-click into a dead action believing the click missed.
      showMessage(
          I18n.text("lobby.LobbyGamePanel.gameStarting.title"),
          I18n.text("lobby.LobbyGamePanel.gameStarting.message"));
      return;
    }
    if (!Boolean.TRUE.equals(game.getLobbyGame().getRelayed())) {
      GameProcess.joinGame(description, playerName);
      return;
    }
    if (!useRelayServers()) {
      showMessage(
          I18n.text("lobby.LobbyGameLauncher.settingNeeded.title"),
          I18n.text("lobby.LobbyGameLauncher.settingNeeded.message"));
      return;
    }
    joinOnRelayServer(game);
  }

  private void joinOnRelayServer(final LobbyGameListing game) {
    String question = I18n.text("lobby.LobbyGameLauncher.password");
    boolean needsPassword = Boolean.TRUE.equals(game.getLobbyGame().getPassworded());
    while (true) {
      final Optional<String> password = needsPassword ? askForPassword(question) : Optional.of("");
      final var answer =
          password.flatMap(
              entered -> askLobby(() -> passRequester.joinGame(game.getGameId(), entered)));
      if (answer.isEmpty()) {
        return;
      }
      switch (answer.get().result()) {
        case ADMITTED -> {
          GameProcess.joinRelayGame(answer.get().game());
          return;
        }
        case WRONG_PASSWORD -> {
          question = I18n.text("lobby.LobbyGameLauncher.password.wrong");
          needsPassword = true;
        }
        case TOO_MANY_ATTEMPTS -> {
          showProblem(I18n.text("lobby.LobbyGameLauncher.tooManyAttempts"));
          return;
        }
        case GAME_NOT_FOUND -> {
          showProblem(I18n.text("lobby.LobbyGameLauncher.gameNotFound"));
          return;
        }
      }
    }
  }

  /** Returns empty if the player gives up. */
  private Optional<String> askForPassword(final String question) {
    final JPasswordField passwordField = new JPasswordField(20);
    final JOptionPane optionPane =
        new JOptionPane(
            new Object[] {question, passwordField},
            JOptionPane.QUESTION_MESSAGE,
            JOptionPane.OK_CANCEL_OPTION) {
          private static final long serialVersionUID = 1L;

          @Override
          public void selectInitialValue() {
            passwordField.requestFocusInWindow();
          }
        };
    optionPane
        .createDialog(
            JOptionPane.getFrameForComponent(parent), I18n.text("lobby.LobbyGamePanel.joinGame"))
        .setVisible(true);
    return Integer.valueOf(JOptionPane.OK_OPTION).equals(optionPane.getValue())
        ? Optional.of(new String(passwordField.getPassword()))
        : Optional.empty();
  }

  /** Returns empty if there is no answer, after telling the player so. */
  private <T> Optional<T> askLobby(final Supplier<T> request) {
    try {
      return Optional.of(
          BackgroundTaskRunner.runInBackgroundAndReturn(
              I18n.text("lobby.LobbyGameLauncher.contactingLobby"), request));
    } catch (final FeignException e) {
      log.info("The lobby refused, or did not answer", e);
      showProblem(I18n.text("lobby.LobbyGameLauncher.noAnswer"));
      return Optional.empty();
    } catch (final InterruptedException e) {
      // The player closed the dialog; nobody interrupted this thread, so it need not be told.
      return Optional.empty();
    }
  }

  private void showProblem(final String message) {
    JOptionPane.showMessageDialog(
        JOptionPane.getFrameForComponent(parent),
        message,
        I18n.text("common.error"),
        JOptionPane.ERROR_MESSAGE);
  }

  private void showMessage(final String title, final String message) {
    JOptionPane.showMessageDialog(
        JOptionPane.getFrameForComponent(parent), message, title, JOptionPane.INFORMATION_MESSAGE);
  }
}
