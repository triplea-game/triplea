package games.strategy.engine.framework;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.gameparser.GameParser;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.triplea.delegate.TestDelegate;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapInstaller;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.triplea.io.IoUtils;

/**
 * End-to-end test of the text save file itself: the framing of its sections, telling it apart from
 * a binary save, and the write flag.
 */
class TextGameDataRoundTripTest extends AbstractClientSettingTestCase {

  @TempDir private Path mapsFolder;
  private GameData gameData;

  @BeforeEach
  void startGame() throws IOException {
    ClientSetting.mapFolderOverride.setValue(mapsFolder);
    final Path gameXml = TestMapInstaller.installMap(mapsFolder, "Revised", "revised_test.xml");
    gameData = GameParser.parse(gameXml, false).orElseThrow();
  }

  @Test
  void textSaveKeepsTheNameAndDelegates() throws Exception {
    assertThat(gameData.getDelegates()).as("fixture has delegates to exercise").isNotEmpty();

    final byte[] save = IoUtils.writeToMemory(os -> GameDataManager.saveGameText(os, gameData));
    final GameData reloaded = IoUtils.readFromMemory(save, GameDataManager::loadGame).orElseThrow();

    assertThat(reloaded.getGameName()).isEqualTo(gameData.getGameName());
    assertThat(reloaded.getDelegates()).hasSameSizeAs(gameData.getDelegates());
  }

  @Test
  void writeFlagRoutesSaveFilesToTextFormatAndReadAutoDetects() throws Exception {
    final byte[] legacyBytes = IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, gameData));

    ClientSetting.writeTextSaveFormat.setValue(true);
    final byte[] textBytes =
        IoUtils.writeToMemory(os -> GameDataManager.saveGameForFile(os, gameData));

    assertThat(decompressHead(textBytes))
        .as("flag should route save files to the text format")
        .startsWith("TRIPLEA-JSONL");

    final GameData reloaded =
        IoUtils.readFromMemory(textBytes, GameDataManager::loadGame).orElseThrow();
    assertThat(reloaded.getGameName()).isEqualTo(gameData.getGameName());

    // legacy bytes must still auto-detect and load.
    final GameData reloadedLegacy =
        IoUtils.readFromMemory(legacyBytes, GameDataManager::loadGame).orElseThrow();
    assertThat(reloadedLegacy.getGameName()).isEqualTo(gameData.getGameName());
  }

  /** A player on an older version could not open a text save, which would stop the launch. */
  @Test
  void gameSentToOtherPlayersStaysBinary() throws Exception {
    ClientSetting.writeTextSaveFormat.setValue(true);

    assertThat(decompressHead(gameData.toBytes())).doesNotStartWith("TRIPLEA-JSONL");
  }

  @Test
  void saveCutShortBetweenSectionsFailsToLoad() throws Exception {
    final byte[] saved = IoUtils.writeToMemory(os -> GameDataManager.saveGameText(os, gameData));
    final String text;
    try (GZIPInputStream gz = new GZIPInputStream(new ByteArrayInputStream(saved))) {
      text = new String(gz.readAllBytes(), StandardCharsets.UTF_8);
    }
    final String cutShort = text.substring(0, text.lastIndexOf("{\"section\":\"delegate\""));

    final byte[] cutShortSave =
        IoUtils.writeToMemory(
            os -> {
              try (GZIPOutputStream gz = new GZIPOutputStream(os)) {
                gz.write(cutShort.getBytes(StandardCharsets.UTF_8));
              }
            });

    final Optional<GameData> loaded =
        IoUtils.readFromMemory(cutShortSave, GameDataManager::loadGame);
    assertThat(loaded).isEmpty();
  }

  @Test
  void gameWhoseDelegateIsNotTextIsSavedAsJava() throws Exception {
    final IDelegate delegate = new TestDelegate();
    delegate.initialize("test", "Test");
    gameData.addDelegate(delegate);

    final byte[] save = IoUtils.writeToMemory(os -> GameDataManager.saveGameText(os, gameData));

    final GameData loaded = IoUtils.readFromMemory(save, GameDataManager::loadGame).orElseThrow();
    assertThat(decompressHead(save)).doesNotStartWith("TRIPLEA-JSONL");
    assertThat(loaded.getDelegateOptional("test")).isPresent();
  }

  @Test
  void gameWhoseDelegatesTextAltersIsSavedAsJava() throws Exception {
    // UTF-8 can't encode half a surrogate pair, and has a question mark instead
    gameData.getMoveDelegate().initialize("move", "Move \uD83D");

    final byte[] save = IoUtils.writeToMemory(os -> GameDataManager.saveGameText(os, gameData));

    final GameData loaded = IoUtils.readFromMemory(save, GameDataManager::loadGame).orElseThrow();
    assertThat(decompressHead(save)).doesNotStartWith("TRIPLEA-JSONL");
    assertThat(loaded.getMoveDelegate().getDisplayName()).isEqualTo("Move \uD83D");
  }

  private static String decompressHead(final byte[] gzipped) throws Exception {
    try (GZIPInputStream gz = new GZIPInputStream(new ByteArrayInputStream(gzipped))) {
      return new String(gz.readNBytes(16), StandardCharsets.UTF_8);
    }
  }
}
