package games.strategy.engine.framework.save.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.delegate.DelegateExecutionManager;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.triplea.java.Interruptibles;

class GameDataWriterTest extends AbstractClientSettingTestCase {
  @TempDir private Path folder;
  private Path existingSave;

  @BeforeEach
  void createExistingSave() throws IOException {
    existingSave = Files.writeString(folder.resolve("existing.tsvg"), "earlier save");
  }

  private static DelegateExecutionManager givenABusyGame() throws InterruptedException {
    final DelegateExecutionManager busy = mock(DelegateExecutionManager.class);
    when(busy.blockDelegateExecution(anyInt())).thenReturn(false);
    return busy;
  }

  @Test
  void savingABusyGameFailsAndKeepsTheExistingFile() throws Exception {
    final DelegateExecutionManager busy = givenABusyGame();

    assertThatThrownBy(() -> GameDataWriter.writeToFile(new GameData(), busy, existingSave))
        .isInstanceOf(IOException.class);

    assertThat(folder).isDirectoryContaining(existingSave::equals);
    assertThat(existingSave).hasContent("earlier save");
  }

  @Test
  void savingABusyGameForAClientFailsInsteadOfSendingNothing() throws Exception {
    final DelegateExecutionManager busy = givenABusyGame();

    assertThatThrownBy(() -> GameDataWriter.writeToBytes(new GameData(), busy))
        .isInstanceOf(IllegalStateException.class);
  }

  /** Other accounts on the computer can read a save if they can read other new files. */
  @Test
  @DisabledOnOs(OS.WINDOWS)
  void saveHasThePermissionsOfAnyNewFile() throws Exception {
    final Path save = folder.resolve("new.tsvg");

    GameDataWriter.writeToFile(save, out -> out.write(1));

    assertThat(Files.getPosixFilePermissions(save))
        .isEqualTo(Files.getPosixFilePermissions(existingSave));
  }

  @Test
  void writingFailsHalfwayAndKeepsTheExistingFile() {
    assertThatThrownBy(
            () ->
                GameDataWriter.writeToFile(
                    existingSave,
                    out -> {
                      out.write(1);
                      throw new IOException("disk full");
                    }))
        .hasMessage("disk full");

    assertThat(folder).isDirectoryNotContaining(file -> !file.equals(existingSave));
    assertThat(existingSave).hasContent("earlier save");
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void gameIsWrittenAndCanGoOn(final boolean asText) throws IOException {
    ClientSetting.writeTextSaveFormat.setValue(asText);
    final GameData game = TestMapGameData.REVISED.getGameData();
    final DelegateExecutionManager delegateExecution = new DelegateExecutionManager();
    final Path file = folder.resolve("save.tsvg");

    GameDataWriter.writeToFile(game, delegateExecution, file);

    assertThat(GameDataManager.loadGame(file).orElseThrow().getGameName())
        .isEqualTo(game.getGameName());
    assertThat(runDelegate(delegateExecution)).succeedsWithin(Duration.ofSeconds(5));
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void callerIsToldThatTheFileCanNotBeWritten(final boolean asText) {
    ClientSetting.writeTextSaveFormat.setValue(asText);
    final GameData game = TestMapGameData.REVISED.getGameData();
    final Path file = folder.resolve("missing folder").resolve("save.tsvg");

    assertThatThrownBy(() -> GameDataWriter.writeToFile(game, new DelegateExecutionManager(), file))
        .isInstanceOf(IOException.class);
  }

  @ParameterizedTest
  @EnumSource
  void gameGoesOnWhileTextSaveIsWritten(final SaveQueue.Kind kind) throws IOException {
    ClientSetting.writeTextSaveFormat.setValue(true);
    final GameData game = TestMapGameData.REVISED.getGameData();
    final DelegateExecutionManager delegateExecution = new DelegateExecutionManager();
    final Path file = folder.resolve("save.tsvg");
    final CountDownLatch diskWorks = new CountDownLatch(1);
    GameDataWriter.TEXT_SAVES.add(
        folder, SaveQueue.Kind.AUTOSAVE, () -> Interruptibles.await(diskWorks));

    final CompletableFuture<?> save =
        GameDataWriter.startWritingToFile(game, delegateExecution, file, kind);
    assertThat(runDelegate(delegateExecution)).succeedsWithin(Duration.ofSeconds(5));
    game.getSequence().setRound(7);
    assertThat(file).doesNotExist();
    diskWorks.countDown();

    assertThat(save).succeedsWithin(Duration.ofSeconds(30));
    assertThat(GameDataManager.loadGame(file).orElseThrow().getSequence().getRound()).isEqualTo(1);
  }

  /** A save made in the middle of what a delegate does would hold only a part of that. */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void delegatesStandStillWhileTheGameIsCopied(final boolean asText) throws IOException {
    ClientSetting.writeTextSaveFormat.setValue(asText);
    final GameData game = TestMapGameData.REVISED.getGameData();
    final DelegateExecutionManager delegateExecution = new DelegateExecutionManager();
    final IDelegate delegate = mock(IDelegate.class);
    when(delegate.getName()).thenReturn("test");
    when(delegate.getDisplayName())
        .then(
            invocation -> {
              assertThat(runDelegate(delegateExecution)).failsWithin(Duration.ofMillis(100));
              return "Test";
            });
    game.addDelegate(delegate);

    GameDataWriter.startWritingToFile(game, delegateExecution, folder.resolve("save.tsvg")).join();

    verify(delegate, atLeastOnce()).getDisplayName();
  }

  @Test
  void saveCanBeOpenedWhileItIsReplaced() throws IOException {
    ClientSetting.writeTextSaveFormat.setValue(true);
    final GameData game = TestMapGameData.REVISED.getGameData();
    final DelegateExecutionManager delegateExecution = new DelegateExecutionManager();
    final Path file = folder.resolve("save.tsvg");
    GameDataWriter.writeToFile(game, delegateExecution, file);

    game.getSequence().setRound(2);
    final CompletableFuture<?> save =
        GameDataWriter.startWritingToFile(game, delegateExecution, file);

    int round;
    do {
      round = GameDataManager.loadGame(file).orElseThrow().getSequence().getRound();
      assertThat(round).isIn(1, 2);
    } while (!save.isDone());
    assertThat(GameDataManager.loadGame(file).orElseThrow().getSequence().getRound()).isEqualTo(2);
  }

  private static CompletableFuture<Void> runDelegate(
      final DelegateExecutionManager delegateExecution) {
    return CompletableFuture.runAsync(
        () -> {
          delegateExecution.enterDelegateExecution();
          delegateExecution.leaveDelegateExecution();
        });
  }
}
