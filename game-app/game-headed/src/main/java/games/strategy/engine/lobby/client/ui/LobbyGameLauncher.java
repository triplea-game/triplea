package games.strategy.engine.lobby.client.ui;

import com.google.common.base.Strings;
import feign.FeignException;
import games.strategy.engine.auto.update.EngineVersionCheck;
import games.strategy.engine.framework.GameProcess;
import games.strategy.engine.framework.GameRunner;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.relay.NextHost;
import games.strategy.engine.framework.relay.RelayPassRequester;
import games.strategy.engine.framework.startup.ui.ServerOptions;
import games.strategy.engine.framework.ui.background.BackgroundTaskRunner;
import games.strategy.net.NetworkVersion;
import games.strategy.triplea.settings.ClientSetting;
import java.awt.Component;
import java.awt.Frame;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.triplea.domain.data.UserName;
import org.triplea.http.client.lobby.game.lobby.watcher.LobbyGame;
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
  /** The next host has to read a question first, and to load the game. */
  private static final Duration MAX_WAIT_FOR_NEXT_HOST = Duration.ofMinutes(5);

  private final Component parent;
  private final LobbyGameListingModel gameListingModel;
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
      final char[] password = options.getPassword();
      hostOnRelayServer(
          password == null ? null : new String(password),
          options.getComments(),
          () -> hostOnThisComputer(options));
    } else {
      hostOnThisComputer(options);
    }
  }

  private static boolean useRelayServers() {
    return ClientSetting.useWebsocketTransport.getValue().orElse(false);
  }

  private void hostOnRelayServer(
      @Nullable final String password, final String comments, final Runnable whenNoRelayHasRoom) {
    askLobby(() -> passRequester.reserveGame(password))
        .ifPresent(
            reservation -> {
              switch (reservation.result()) {
                case RESERVED -> GameProcess.hostRelayGame(reservation.game(), comments);
                case NO_RELAY_AVAILABLE -> whenNoRelayHasRoom.run();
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
    joinOnRelayServer(game, "");
  }

  /**
   * @param knownPassword Empty to ask the player for it, if the game has one.
   */
  private void joinOnRelayServer(final LobbyGameListing game, final String knownPassword) {
    String question = I18n.text("lobby.LobbyGameLauncher.password");
    boolean needsPassword =
        Boolean.TRUE.equals(game.getLobbyGame().getPassworded()) && knownPassword.isEmpty();
    while (true) {
      final Optional<String> password =
          needsPassword ? askForPassword(question) : Optional.of(knownPassword);
      final var answer =
          password.flatMap(
              entered -> askLobby(() -> passRequester.joinGame(game.getGameId(), entered)));
      if (answer.isEmpty()) {
        return;
      }
      switch (answer.get().result()) {
        case ADMITTED -> {
          GameProcess.joinRelayGame(
              answer.get().game(),
              nextHost ->
                  SwingUtilities.invokeLater(
                      () -> goOn(nextHost, game.getLobbyGame(), password.get())));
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

  /** Hosts the game again, from the copy that the player has saved, or joins the one who does. */
  private void goOn(final NextHost nextHost, final LobbyGame lostGame, final String password) {
    if (nextHost.playerName().equals(playerName.getValue())) {
      hostOnRelayServer(
          Strings.emptyToNull(password),
          Strings.nullToEmpty(lostGame.getComments()),
          () -> showProblem(I18n.text("lobby.LobbyGameLauncher.noRelayForNextHost")));
      return;
    }
    final JDialog waitDialog = showWaitDialog(nextHost.playerName());
    final Instant start = Instant.now();
    final Timer timer = new Timer(1000, null);
    timer.addActionListener(
        e -> {
          final Optional<LobbyGameListing> game =
              gameListingModel.findRelayGame(nextHost.playerName(), nextHost.gameName());
          final boolean cancelled = !waitDialog.isVisible();
          final boolean tooLate = Instant.now().isAfter(start.plus(MAX_WAIT_FOR_NEXT_HOST));
          if (!cancelled && game.isEmpty() && !tooLate) {
            return;
          }
          timer.stop();
          waitDialog.dispose();
          if (cancelled) {
            return;
          }
          if (game.isPresent()) {
            joinOnRelayServer(game.get(), password);
          } else {
            showProblem(
                I18n.text("lobby.LobbyGameLauncher.nextHostMissing", nextHost.playerName()));
          }
        });
    timer.start();
  }

  /** Leaves the lobby usable. It is hidden once the player gives up. */
  private JDialog showWaitDialog(final String nextHost) {
    final JDialog dialog =
        new JOptionPane(
                I18n.text("lobby.LobbyGameLauncher.waitingForNextHost", nextHost),
                JOptionPane.INFORMATION_MESSAGE,
                JOptionPane.DEFAULT_OPTION,
                null,
                new Object[] {I18n.text("common.cancel")})
            .createDialog(
                JOptionPane.getFrameForComponent(parent),
                I18n.text("lobby.LobbyGamePanel.joinGame"));
    dialog.setModal(false);
    dialog.setVisible(true);
    return dialog;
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
