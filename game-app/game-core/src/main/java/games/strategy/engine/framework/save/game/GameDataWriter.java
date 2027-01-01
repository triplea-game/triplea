package games.strategy.engine.framework.save.game;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.data.GameData;
import games.strategy.engine.delegate.DelegateExecutionManager;
import games.strategy.engine.framework.GameDataManager;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import lombok.experimental.UtilityClass;
import org.triplea.io.IoUtils;
import org.triplea.java.function.ThrowingConsumer;
import org.triplea.java.function.ThrowingSupplier;

/** Responsible to write game data to a file or output bytes. */
@UtilityClass
public class GameDataWriter {
  @VisibleForTesting static final SaveQueue TEXT_SAVES = SaveQueue.finishedBeforeExit();

  /**
   * Sets who tells the player that saves were lost while the program exits. The program waits for
   * {@code handler}, so that must return even if nobody reacts.
   */
  public static void setLostSavesHandler(final Consumer<String> handler) {
    TEXT_SAVES.setLostSavesHandler(handler);
  }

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
   * Copies the game as text, see {@link GameDataManager#copyAsTextOnly}. The game can go on while
   * the result of this writes the copy.
   */
  public static ThrowingSupplier<byte[], IOException> copyAsTextOnly(
      final GameData gameData, final DelegateExecutionManager delegateExecutionManager)
      throws IOException {
    acquireDelegateLock(delegateExecutionManager);
    try {
      return GameDataManager.copyAsTextOnly(gameData);
    } finally {
      delegateExecutionManager.resumeDelegateExecution();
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
    final @Nullable Throwable problem =
        startWritingToFile(gameData, delegateExecutionManager, file, SaveQueue.Kind.AWAITED).join();
    if (problem instanceof IOException e) {
      throw e;
    }
    if (problem != null) {
      throw new IOException(problem);
    }
  }

  /**
   * Writes an autosave. Like {@link #writeToFile}, but a text save is only copied before this
   * returns, and written while the game goes on. If that writing fails, it is logged.
   *
   * @throws IOException If the game could not be copied, eg: because it is busy.
   */
  public static CompletableFuture<?> startWritingToFile(
      final GameData gameData,
      final DelegateExecutionManager delegateExecutionManager,
      final Path file)
      throws IOException {
    return startWritingToFile(gameData, delegateExecutionManager, file, SaveQueue.Kind.AUTOSAVE);
  }

  @VisibleForTesting
  static CompletableFuture<Throwable> startWritingToFile(
      final GameData gameData,
      final DelegateExecutionManager delegateExecutionManager,
      final Path file,
      final SaveQueue.Kind kind)
      throws IOException {
    acquireDelegateLock(delegateExecutionManager);
    try {
      if (GameDataManager.isTextSaveFormatEnabled()) {
        final ThrowingConsumer<OutputStream, IOException> save =
            GameDataManager.copyForTextSave(gameData);
        return TEXT_SAVES.add(file, kind, () -> writeToFile(file, save));
      }
      writeToFile(file, out -> GameDataManager.saveGame(out, gameData));
    } finally {
      delegateExecutionManager.resumeDelegateExecution();
    }
    return CompletableFuture.completedFuture(null);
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
