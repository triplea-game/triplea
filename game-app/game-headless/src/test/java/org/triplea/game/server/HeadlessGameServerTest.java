package org.triplea.game.server;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.framework.HeadlessAutoSaveFileUtils;
import games.strategy.engine.framework.ServerGame;
import games.strategy.triplea.settings.ClientSetting;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sonatype.goodies.prefs.memory.MemoryPreferences;

class HeadlessGameServerTest {
  private final ServerGame serverGame = mock(ServerGame.class);

  @BeforeEach
  void setUp(@TempDir final Path saveGamesFolder) {
    ClientSetting.setPreferences(new MemoryPreferences());
    ClientSetting.saveGamesFolderPath.setValue(saveGamesFolder);
  }

  @AfterEach
  void tearDown() {
    ClientSetting.resetPreferences();
  }

  @Test
  @DisplayName("Shutting down mid-game saves the game to the slot the bot loads on restart")
  void savesRunningGame() throws Exception {
    when(serverGame.isGameSequenceRunning()).thenReturn(true);

    HeadlessGameServer.saveOnShutdown(serverGame, null);

    verify(serverGame).saveGame(new HeadlessAutoSaveFileUtils().getHeadlessAutoSaveFile());
  }

  @Test
  @DisplayName("A game stopped before the shutdown keeps the save made when it was stopped")
  void doesNotSaveStoppedGame() throws Exception {
    when(serverGame.isGameSequenceRunning()).thenReturn(true);
    when(serverGame.isGameOver()).thenReturn(true);

    HeadlessGameServer.saveOnShutdown(serverGame, null);

    verify(serverGame, never()).saveGame(any());
  }

  @Test
  @DisplayName("A game that ended in victory does not replace the autosave")
  void doesNotSaveWonGame() throws Exception {
    when(serverGame.isGameSequenceRunning()).thenReturn(false);

    HeadlessGameServer.saveOnShutdown(serverGame, null);

    verify(serverGame, never()).saveGame(any());
  }
}
