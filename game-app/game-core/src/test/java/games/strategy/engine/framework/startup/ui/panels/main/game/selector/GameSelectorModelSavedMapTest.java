package games.strategy.engine.framework.startup.ui.panels.main.game.selector;

import static games.strategy.triplea.xml.TestMapInstaller.installMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.withSettings;

import games.strategy.engine.ClientFileSystemHelper;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.gameparser.GameParser;
import games.strategy.engine.delegate.DelegateExecutionManager;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameRunner;
import games.strategy.engine.framework.LogRecorder;
import games.strategy.engine.framework.OtherMapVersion;
import games.strategy.engine.framework.SavedMapException;
import games.strategy.engine.framework.save.game.GameDataWriter;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockMakers;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

/** Loads a save whose map was updated since. */
class GameSelectorModelSavedMapTest extends AbstractClientSettingTestCase {
  @TempDir private Path mapsFolder;
  @TempDir private Path savesFolder;
  private Path save;
  private final GameSelectorModel model = new GameSelectorModel();

  @BeforeEach
  void saveGameAndUpdateItsMap() throws IOException {
    ClientSetting.mapFolderOverride.setValue(mapsFolder);
    final Path gameXml = installMap(mapsFolder, "Revised", "revised_test.xml");
    final GameData game = GameParser.parse(gameXml, false).orElseThrow();
    save = savesFolder.resolve("game.tsvg");
    GameDataManager.saveGameText(Files.newOutputStream(save), game);
    Files.writeString(gameXml, "<!-- new version -->", StandardOpenOption.APPEND);
    model.setReadyForSaveLoad();
  }

  @Test
  void saveIsNotLoadedWhereNobodyCanBeAsked() {
    assertThat(model.loadSave(save)).isFalse();

    assertThat(model.getGameData()).isNull();
  }

  @Test
  void callerThatCanAskGetsTheProblem() {
    assertThatThrownBy(() -> model.loadSave(save, OtherMapVersion.REFUSED))
        .isInstanceOfSatisfying(
            SavedMapException.class,
            e -> assertThat(e.getProblem()).isEqualTo(SavedMapException.Problem.OTHER_VERSION));

    assertThat(model.getGameData()).isNull();
  }

  @Test
  void saveIsLoadedIfThePlayerWantsToTry() throws Exception {
    assertThat(model.loadSave(save, OtherMapVersion.ACCEPTED)).isTrue();

    assertThat(model.getGameData()).isNotNull();
    assertThat(model.getFileName()).isEqualTo("game.tsvg");
  }

  @Test
  void hostWhoLostTheConnectionLearnsWhichSaveIsNotOpened() {
    ClientSetting.defaultGameUri.setValue(save.toUri().toString());
    try (MockedStatic<ClientFileSystemHelper> files =
            mockStatic(
                ClientFileSystemHelper.class,
                withSettings()
                    .mockMaker(MockMakers.INLINE)
                    .defaultAnswer(Mockito.CALLS_REAL_METHODS));
        LogRecorder log = new LogRecorder(GameSelectorModel.class)) {
      files.when(ClientFileSystemHelper::getUserRootFolder).thenReturn(savesFolder);

      model.loadDefaultGameSameThread();

      assertThat(log.getMessages())
          .singleElement(InstanceOfAssertFactories.STRING)
          .contains("'game.tsvg'")
          .contains("made with another version of the map 'Revised'")
          .contains("open it with 'Saved Game'");
    }
  }

  @Test
  void botGoesOnWithItsGameAfterItsMapWasUpdated() throws Exception {
    ClientSetting.writeTextSaveFormat.setValue(true);
    final Path gameXml = installMap(mapsFolder, "Revised", "revised_test.xml");
    final GameData game = GameParser.parse(gameXml, false).orElseThrow();
    final Path autoSave = savesFolder.resolve("autosave.tsvg");
    System.setProperty(GameRunner.TRIPLEA_HEADLESS, "true");
    try {
      GameDataWriter.writeToFile(game, new DelegateExecutionManager(), autoSave);
    } finally {
      System.clearProperty(GameRunner.TRIPLEA_HEADLESS);
    }
    Files.writeString(gameXml, "<!-- new version -->", StandardOpenOption.APPEND);

    assertThat(model.loadHeadlessAutoSave(autoSave)).isTrue();

    assertThat(model.getGameName()).isEqualTo(game.getGameName());
  }

  /** The bot didn't write such a save itself. */
  @Test
  void textAutoSaveOfBotIsSetAside() {
    assertThat(model.loadHeadlessAutoSave(save)).isFalse();

    assertThat(save).doesNotExist();
    assertThat(savesFolder.resolve("unloadable/game.tsvg")).exists();
  }
}
