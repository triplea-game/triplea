package games.strategy.engine.framework;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.gameparser.GameParser;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapInstaller;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import org.triplea.io.IoUtils;

class TextGameDataReaderTest extends AbstractClientSettingTestCase {

  @TempDir private Path mapsFolder;
  private GameData gameData;

  @BeforeEach
  void startGame() throws IOException {
    ClientSetting.mapFolderOverride.setValue(mapsFolder);
    final Path gameXml = TestMapInstaller.installMap(mapsFolder, "Revised", "revised_test.xml");
    gameData = GameParser.parse(gameXml, false).orElseThrow();
  }

  @Test
  void binarySaveIsNotReadAsText() throws Exception {
    final ByteArrayOutputStream save = new ByteArrayOutputStream();
    GameDataManager.saveGameUncompressed(save, gameData, GameDataManager.Options.forSaveGame());

    assertThatThrownBy(
            () ->
                TextGameDataReader.load(
                    new ByteArrayInputStream(save.toByteArray()), OtherMapVersion.REFUSED))
        .isInstanceOf(IOException.class)
        .hasMessageContaining("Not a text-format save");
  }

  /** The message is a warning, since the player sees those in a window. */
  @Test
  void playerIsToldThatASaveOfANewerVersionNeedsAnUpdate() throws Exception {
    final ByteArrayOutputStream save = new ByteArrayOutputStream();
    try (var gzip = new GZIPOutputStream(save)) {
      gzip.write(withFirstLine("TRIPLEA-JSONL v2", writeText(gameData)));
    }
    final var appender = new ListAppender<ILoggingEvent>();
    appender.start();
    final Logger logger = (Logger) LoggerFactory.getLogger(GameDataManager.class);
    logger.setLevel(Level.WARN);
    logger.addAppender(appender);
    try {
      assertThat(GameDataManager.loadGame(new ByteArrayInputStream(save.toByteArray()))).isEmpty();
    } finally {
      logger.detachAppender(appender);
      logger.setLevel(null);
    }

    assertThat(appender.list)
        .extracting(ILoggingEvent::getLevel, ILoggingEvent::getFormattedMessage)
        .containsExactly(
            tuple(
                Level.WARN,
                "This save game was made with a newer version of TripleA. "
                    + "Update TripleA to the latest version to open it."));
  }

  private static byte[] withFirstLine(final String firstLine, final byte[] save) {
    final String text = new String(save, StandardCharsets.UTF_8);
    return (firstLine + text.substring(text.indexOf('\n'))).getBytes(StandardCharsets.UTF_8);
  }

  private static byte[] writeText(final GameData data) throws IOException {
    final byte[] save = IoUtils.writeToMemory(os -> GameDataManager.saveGameText(os, data));
    return new GZIPInputStream(new ByteArrayInputStream(save)).readAllBytes();
  }
}
