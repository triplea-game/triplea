package games.strategy.engine.framework.startup.mc;

import games.strategy.engine.framework.IGame;
import games.strategy.engine.framework.startup.login.ClientLoginUi;
import java.util.Optional;
import org.triplea.game.chat.ChatModel;

/** User interaction needed by {@link ClientModel} while joining and starting a hosted game. */
public interface ClientModelUi extends ClientLoginUi {
  /** Asks the user which host to join and under what name; empty if the user cancels. */
  Optional<ClientModel.ClientProps> promptForClientProps(String defaultPlayerName);

  void showInvalidPort(int port);

  void showLoginFailed(String message);

  void showConnectionError(String errorMessage);

  /** Returns the user to game type selection and tells them why they could not join. */
  void showCannotJoinGame(String reason);

  /**
   * @param reason In words for the player, or empty if none is known.
   */
  void showConnectionLost(String reason);

  /**
   * Asks whether to go on with a game whose host is gone.
   *
   * @param nextHost Who hosts it from now on.
   * @param isLocalPlayer Whether that is the player who is asked.
   */
  boolean askToGoOnWithNextHost(String lostHost, String nextHost, boolean isLocalPlayer);

  /**
   * Asks whether to save a game that the host has ended. Returns without waiting for the answer.
   */
  void offerToSave(IGame endedGame);

  /**
   * Asks whether to download a map that the host's game needs. Returns without waiting for the
   * answer.
   *
   * @param whenInstalled Runs once the map is downloaded and installed.
   */
  void offerMapDownload(String mapName, Runnable whenInstalled);

  void showHostBotWelcome(ChatModel chat);

  void showGameLoading();

  void hideGameLoading();

  void hideMainFrame();

  void endProgram();
}
