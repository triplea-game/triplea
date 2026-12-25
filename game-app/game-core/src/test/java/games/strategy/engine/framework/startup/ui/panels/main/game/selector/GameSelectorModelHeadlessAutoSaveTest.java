package games.strategy.engine.framework.startup.ui.panels.main.game.selector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import games.strategy.engine.framework.GameDataManager;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GameSelectorModelHeadlessAutoSaveTest extends AbstractClientSettingTestCase {
  @TempDir private Path autoSaveFolder;

  private final GameSelectorModel gameSelectorModel = new GameSelectorModel();

  @BeforeEach
  void allowSaveLoadingOutsideOfHeadlessMode() {
    gameSelectorModel.setReadyForSaveLoad();
  }

  @Test
  void loadedAutoSaveStaysInPlace() throws IOException {
    final Path autoSave = autoSaveFolder.resolve("autosave_Bot_autosave.tsvg");
    GameDataManager.saveGame(
        Files.newOutputStream(autoSave), TestMapGameData.VICTORY_TEST.getGameData());

    assertThat(gameSelectorModel.loadHeadlessAutoSave(autoSave)).isTrue();

    assertThat(gameSelectorModel.getGameData()).isNotNull();
    assertThat(gameSelectorModel.getFileName()).isEqualTo("autosave_Bot_autosave.tsvg");
    assertThat(autoSave).exists();
    assertThat(autoSaveFolder.resolve("unloadable")).isEmptyDirectory();
  }

  @Test
  void unreadableAutoSaveIsSetAside() throws IOException {
    final Path autoSave = autoSaveFolder.resolve("autosave_Bot_autosave.tsvg");
    Files.writeString(autoSave, "not a save game");

    assertThat(gameSelectorModel.loadHeadlessAutoSave(autoSave)).isFalse();

    assertThat(autoSave).doesNotExist();
    assertThat(autoSaveFolder.resolve("unloadable/autosave_Bot_autosave.tsvg"))
        .hasContent("not a save game");
  }

  /** The JVM can exit at any point of the load, so the autosave must be out of the way by then. */
  @Test
  void autoSaveIsSetAsideWhenLoadRunsOutOfMemory() throws IOException {
    final Path autoSave = autoSaveFolder.resolve("autosave_Bot_autosave.tsvg");
    GameDataManager.saveGame(
        Files.newOutputStream(autoSave), TestMapGameData.VICTORY_TEST.getGameData());
    gameSelectorModel.addObserver(
        (observable, gameData) -> {
          throw new OutOfMemoryError("simulated");
        });

    assertThatThrownBy(() -> gameSelectorModel.loadHeadlessAutoSave(autoSave))
        .isInstanceOf(OutOfMemoryError.class);

    assertThat(autoSave).doesNotExist();
    assertThat(autoSaveFolder.resolve("unloadable/autosave_Bot_autosave.tsvg")).exists();
  }

  @Test
  void missingAutoSaveIsNotLoaded() {
    assertThat(gameSelectorModel.loadHeadlessAutoSave(autoSaveFolder.resolve("missing.tsvg")))
        .isFalse();

    assertThat(gameSelectorModel.getGameData()).isNull();
  }
}
