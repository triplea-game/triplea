package games.strategy.engine.framework.save.game;

import games.strategy.engine.data.GameData;
import games.strategy.engine.delegate.DelegateExecutionManager;
import games.strategy.engine.framework.GameDataManager;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import lombok.experimental.UtilityClass;
import org.triplea.io.IoUtils;
import org.triplea.java.function.ThrowingConsumer;

/** Responsible to write game data to a file or output bytes. */
@UtilityClass
public class GameDataWriter {

  public static byte[] writeToBytes(
      final GameData gameData, final DelegateExecutionManager delegateExecutionManager) {
    try {
      return IoUtils.writeToMemory(
          outputStream ->
              GameDataWriter.writeToOutputStream(gameData, outputStream, delegateExecutionManager));
    } catch (final IOException e) {
      throw new IllegalStateException(e);
    }
  }

  /**
   * Saves the game to {@code file}. An existing file is only replaced once the game is saved.
   *
   * @throws IOException If the game could not be saved, eg: because it is busy.
   */
  public static void writeToFile(
      final GameData gameData,
      final DelegateExecutionManager delegateExecutionManager,
      final Path file)
      throws IOException {
    acquireDelegateLock(delegateExecutionManager);
    try {
      writeToFile(file, out -> GameDataManager.saveGameForFile(out, gameData));
    } finally {
      delegateExecutionManager.resumeDelegateExecution();
    }
  }

  /** Writes {@code file}. An existing file is only replaced once {@code writer} has succeeded. */
  public static void writeToFile(
      final Path file, final ThrowingConsumer<OutputStream, IOException> writer)
      throws IOException {
    // Not Files#createTempFile, which on Linux and macOS makes a file that only its owner can read.
    final Path tempFile =
        file.resolveSibling(file.getFileName() + "." + UUID.randomUUID() + ".tmp");
    try {
      try (OutputStream out = Files.newOutputStream(tempFile)) {
        writer.accept(out);
      }
      Files.move(tempFile, file, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(tempFile);
    }
  }

  private static void writeToOutputStream(
      final GameData gameData,
      final OutputStream out,
      final DelegateExecutionManager delegateExecutionManager)
      throws IOException {
    acquireDelegateLock(delegateExecutionManager);
    try {
      GameDataManager.saveGame(out, gameData);
    } finally {
      delegateExecutionManager.resumeDelegateExecution();
    }
  }

  private static void acquireDelegateLock(final DelegateExecutionManager delegateExecutionManager)
      throws IOException {
    try {
      if (!delegateExecutionManager.blockDelegateExecution(12_000)) {
        throw new IOException("The game is busy. Please try again in a moment.");
      }
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("Interrupted while waiting to save the game", e);
    }
  }
}
