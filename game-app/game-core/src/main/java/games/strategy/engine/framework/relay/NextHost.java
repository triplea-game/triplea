package games.strategy.engine.framework.relay;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import games.strategy.engine.framework.CliProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;

/**
 * Who goes on with a game whose host is gone. The process of the game writes this into a file for
 * the lobby window that started it, and ends: only the lobby window can host and join games in the
 * lobby. The file exists for as long as the lobby window can read it.
 *
 * @param gameName What the lobby lists the game as.
 */
@Slf4j
public record NextHost(String playerName, String gameName) {
  private static final Gson GSON = new Gson();

  /** For the lobby window, which names the file to the new process. */
  public static Path createFile() throws IOException {
    final Path file = Files.createTempFile("triplea-next-host", ".json");
    file.toFile().deleteOnExit();
    return file;
  }

  /** Returns the file for this process, if a lobby window waits for it. */
  public static Optional<Path> findFile() {
    return Optional.ofNullable(System.getProperty(CliProperties.TRIPLEA_NEXT_HOST_FILE))
        .map(Path::of)
        .filter(Files::exists);
  }

  public void writeTo(final Path file) throws IOException {
    Files.writeString(file, GSON.toJson(this));
  }

  /** Returns what the process has written, if anything, and deletes the file. */
  public static Optional<NextHost> take(final Path file) {
    try {
      final String json = Files.readString(file);
      Files.delete(file);
      return Optional.ofNullable(GSON.fromJson(json, NextHost.class));
    } catch (final IOException | JsonParseException e) {
      log.info("Could not read who goes on with the game", e);
      return Optional.empty();
    }
  }
}
