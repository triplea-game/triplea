package games.strategy.engine.framework.relay;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import games.strategy.engine.ClientFileSystemHelper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.KeyPair;
import java.util.Optional;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.triplea.http.client.lobby.game.relay.Ed25519;

/**
 * Keeps the key pair of the player who uses this installation. A player who comes back to a game on
 * a relay server is recognised by it, and not by name, because anybody can take the name of a
 * player who has no lobby account.
 *
 * <p>The file is no setting, since settings can be synced to other computers, and only its owner
 * can read it. On Windows, that is so for everything in a user's own folder.
 */
@Slf4j
@AllArgsConstructor
public class PlayerKeyFile {
  private static final Gson GSON = new Gson();

  private final Path file;

  public PlayerKeyFile() {
    this(ClientFileSystemHelper.getUserRootFolder().resolve("player-key.json"));
  }

  /**
   * Returns the stored keys. If there are none, or they are of no use, makes and stores new ones.
   */
  public KeyPair loadOrCreate() {
    return load().orElseGet(this::create);
  }

  private Optional<KeyPair> load() {
    if (Files.notExists(file)) {
      return Optional.empty();
    }
    try {
      return Optional.ofNullable(GSON.fromJson(Files.readString(file), PlayerKeys.class))
          .map(PlayerKeys::toKeyPair);
    } catch (final IOException | JsonParseException | IllegalArgumentException e) {
      // Without the exception's message, which can quote from the file
      log.info("Replacing the player key, {} can't be used: {}", file, e.getClass().getName());
      return Optional.empty();
    }
  }

  private KeyPair create() {
    final KeyPair keys = Ed25519.generateKeyPair();
    try {
      save(keys);
    } catch (final IOException e) {
      log.info("The player key works only until the lobby window closes, it can't be saved", e);
    }
    return keys;
  }

  /** Writes to another file first, so that a crash can't leave half a key. */
  private void save(final KeyPair keys) throws IOException {
    Files.createDirectories(file.getParent());
    // Unlike other ways to create a file, this lets nobody but the owner read it.
    final Path newFile = Files.createTempFile(file.getParent(), "player-key", ".tmp");
    try {
      Files.writeString(newFile, GSON.toJson(PlayerKeys.of(keys)));
      Files.move(newFile, file, StandardCopyOption.ATOMIC_MOVE);
    } finally {
      Files.deleteIfExists(newFile);
    }
  }
}
