package games.strategy.engine.framework.save.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.delegate.DelegateExecutionManager;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class GameDataWriterTest {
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
}
