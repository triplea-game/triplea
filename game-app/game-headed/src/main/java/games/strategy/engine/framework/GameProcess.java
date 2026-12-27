package games.strategy.engine.framework;

import static games.strategy.engine.framework.CliProperties.LOBBY_GAME_COMMENTS;
import static games.strategy.engine.framework.CliProperties.LOBBY_URI;
import static games.strategy.engine.framework.CliProperties.SERVER_PASSWORD;
import static games.strategy.engine.framework.CliProperties.TRIPLEA_CLIENT;
import static games.strategy.engine.framework.CliProperties.TRIPLEA_GAME;
import static games.strategy.engine.framework.CliProperties.TRIPLEA_HOST;
import static games.strategy.engine.framework.CliProperties.TRIPLEA_NAME;
import static games.strategy.engine.framework.CliProperties.TRIPLEA_NEXT_HOST_FILE;
import static games.strategy.engine.framework.CliProperties.TRIPLEA_PORT;
import static games.strategy.engine.framework.CliProperties.TRIPLEA_RELAY_GAME;
import static games.strategy.engine.framework.CliProperties.TRIPLEA_SERVER;

import games.strategy.engine.framework.relay.NextHost;
import games.strategy.engine.framework.relay.RelayGame;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import org.triplea.domain.data.UserName;
import org.triplea.game.client.HeadedApplicationContext;
import org.triplea.lobby.common.GameDescription;

public class GameProcess {

  private static String getMainClassName() {
    return new HeadedApplicationContext().getMainClass().getName();
  }

  /** Spawns a new process to host a network game on this computer. */
  public static void hostGame(
      final int port,
      final String playerName,
      final String comments,
      final char[] password,
      final URI lobbyUri) {
    final List<String> commands = ProcessRunnerUtil.createBasicJavaArgs();
    commands.add("-D" + TRIPLEA_SERVER + "=true");
    commands.add("-D" + TRIPLEA_PORT + "=" + port);
    commands.add("-D" + TRIPLEA_NAME + "=" + playerName);
    commands.add("-D" + LOBBY_URI + "=" + lobbyUri);
    commands.add("-D" + LOBBY_GAME_COMMENTS + "=" + comments);
    if (password != null && password.length > 0) {
      commands.add("-D" + SERVER_PASSWORD + "=" + String.valueOf(password));
    }
    addGameFile(commands);
    commands.add(getMainClassName());
    ProcessRunnerUtil.exec(commands);
  }

  /** Spawns a new process to host a game on a relay server. */
  public static void hostRelayGame(final RelayGame relayGame, final String comments) {
    final List<String> commands = ProcessRunnerUtil.createBasicJavaArgs();
    commands.add("-D" + TRIPLEA_SERVER + "=true");
    commands.add("-D" + TRIPLEA_RELAY_GAME + "=true");
    commands.add("-D" + LOBBY_GAME_COMMENTS + "=" + comments);
    addGameFile(commands);
    commands.add(getMainClassName());
    ProcessRunnerUtil.exec(commands, relayGame.toJson());
  }

  private static void addGameFile(final List<String> commands) {
    final String fileName = System.getProperty(TRIPLEA_GAME, "");
    if (!fileName.isEmpty()) {
      commands.add("-D" + TRIPLEA_GAME + "=" + fileName);
    }
  }

  /**
   * Spawns a new process to join a game on a relay server.
   *
   * @param nextHostListener Called if the process ends because the game's host is gone, and the
   *     player wants to go on with the next one.
   */
  public static void joinRelayGame(
      final RelayGame relayGame, final Consumer<NextHost> nextHostListener) {
    final Path nextHostFile;
    try {
      nextHostFile = NextHost.createFile();
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
    final List<String> commands = ProcessRunnerUtil.createBasicJavaArgs();
    commands.add("-D" + TRIPLEA_CLIENT + "=true");
    commands.add("-D" + TRIPLEA_RELAY_GAME + "=true");
    commands.add("-D" + TRIPLEA_NEXT_HOST_FILE + "=" + nextHostFile);
    commands.add(getMainClassName());
    ProcessRunnerUtil.exec(commands, relayGame.toJson())
        .ifPresent(
            process ->
                process
                    .onExit()
                    .thenRun(() -> NextHost.take(nextHostFile).ifPresent(nextHostListener)));
  }

  /** Spawns a new process to join a network game on another computer. */
  public static void joinGame(final GameDescription description, final UserName userName) {
    final GameDescription.GameStatus status = description.getStatus();
    if (GameDescription.GameStatus.LAUNCHING == status) {
      return;
    }

    final List<String> commands = ProcessRunnerUtil.createBasicJavaArgs();
    final String prefix = "-D";
    commands.add(prefix + TRIPLEA_CLIENT + "=true");
    commands.add(prefix + TRIPLEA_PORT + "=" + description.getHostedBy().getPort());
    commands.add(
        prefix + TRIPLEA_HOST + "=" + description.getHostedBy().getAddress().getHostAddress());
    commands.add(prefix + TRIPLEA_NAME + "=" + userName.getValue());
    commands.add(getMainClassName());
    ProcessRunnerUtil.exec(commands);
  }
}
