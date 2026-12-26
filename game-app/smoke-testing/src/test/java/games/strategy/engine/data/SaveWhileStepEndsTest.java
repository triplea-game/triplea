package games.strategy.engine.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.IGame;
import games.strategy.engine.framework.IGameModifiedChannel;
import games.strategy.engine.framework.ServerGame;
import games.strategy.triplea.Constants;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.FutureTask;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A player can save at any time, also in the moment in which a step ends. */
class SaveWhileStepEndsTest {
  @TempDir private Path saveFolder;

  @BeforeAll
  static void setUp() throws IOException {
    GameTestUtils.setUp();
  }

  /** Edit mode goes off after the delegate has ended and before the game moves on. */
  @Test
  void saveIsAtTheNextStepOnceTheDelegateHasEnded() throws Exception {
    final Path save = saveFolder.resolve("save.tsvg");
    final ServerGame game = GameTestUtils.setUpGameWithAis("minimap.xml");
    final GameData gameData = game.getData();
    final FutureTask<Path> saving =
        new FutureTask<>(
            () -> {
              game.saveGame(save);
              return save;
            });
    final Thread saver = new Thread(saving);
    final IGameModifiedChannel listener = mock(IGameModifiedChannel.class);
    doAnswer(
            invocation -> {
              saver.start();
              // The save waits for the game to move on. If it didn't, it would be done here.
              await()
                  .until(
                      () ->
                          Set.of(Thread.State.TIMED_WAITING, Thread.State.TERMINATED)
                              .contains(saver.getState()));
              return null;
            })
        .when(listener)
        .startHistoryEvent("Turning off Edit Mode when switching to AI player");
    GameTestUtils.runStepsUntil(game, "russianPlace");
    gameData.getProperties().set(Constants.EDIT_MODE, true);
    game.getMessengers().registerChannelSubscriber(listener, IGame.GAME_MODIFICATION_CHANNEL);

    GameTestUtils.runStepsUntil(game, "russianEndTurn");

    final GameData loaded = GameDataManager.loadGame(saving.get()).orElseThrow();
    assertThat(loaded.getSequence().getStep().getName())
        .isEqualTo(gameData.getSequence().getStep().getName())
        .isNotEqualTo("russianEndTurn");
  }
}
