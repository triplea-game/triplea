package org.triplea.game.server.debug;

import static games.strategy.triplea.xml.TestMapInstaller.installMap;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import games.strategy.engine.chat.Chat;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.gameparser.GameParser;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import org.triplea.io.IoUtils;

class ChatAppenderTest extends AbstractClientSettingTestCase {
  private final Logger rootLogger = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
  private final Level levelOfTests = rootLogger.getLevel();
  private final Chat chat = mock(Chat.class);

  @BeforeEach
  void logLikeABot() {
    rootLogger.setLevel(Level.INFO);
    ChatAppender.attach(chat);
  }

  @AfterEach
  void logLikeATest() {
    rootLogger.detachAppender("chatMessage");
    rootLogger.setLevel(levelOfTests);
  }

  /** This is how a bot opens the save that a player sends, and the only answer the player gets. */
  @Test
  void chatSaysWhyATextSaveIsRefused(@TempDir final Path mapsFolder) throws Exception {
    ClientSetting.mapFolderOverride.setValue(mapsFolder);
    final Path gameXml = installMap(mapsFolder, "Revised", "revised_test.xml");
    final GameData game = GameParser.parse(gameXml, false).orElseThrow();
    final byte[] save = IoUtils.writeToMemory(out -> GameDataManager.saveGameText(out, game));
    Files.writeString(gameXml, "<!-- new version -->", StandardOpenOption.APPEND);

    GameDataManager.loadGame(new ByteArrayInputStream(save));

    verify(chat).sendMessage(contains("made with another version of the map 'Revised'"));
  }

  @Test
  void emptyLinesOfAWarningAreNotSent() {
    rootLogger.warn("Port 3300 is in use.\n\nClose other TripleA games.");

    verify(chat).sendMessage("[WARN] Port 3300 is in use.");
    verify(chat).sendMessage("[WARN] Close other TripleA games.");
    verifyNoMoreInteractions(chat);
  }
}
