package games.strategy.engine.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.ServerGame;
import games.strategy.triplea.delegate.EndTurnDelegate;
import java.io.IOException;
import java.nio.file.Path;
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

  /**
   * Lets something happen after the step's work is done and before the game moves on. Public,
   * because loading a save creates its delegates by class name.
   */
  public static class EndTurnDelegateWithHook extends EndTurnDelegate {
    private Runnable hook = () -> {};

    @Override
    public void end() {
      super.end();
      hook.run();
    }
  }

  @Test
  void saveIsAtTheNextStepOnceTheDelegateHasEnded() throws Exception {
    final Path save = saveFolder.resolve("save.tsvg");
    final var delegate = new EndTurnDelegateWithHook();
    final GameData gameData = GameTestUtils.loadGameData("minimap.xml");
    delegate.initialize("endTurn", "Turn Complete");
    gameData.addDelegate(delegate);
    final ServerGame game = GameTestUtils.setUpGameWithAis(gameData);
    final Thread saver = new Thread(() -> game.saveGame(save));
    delegate.hook =
        () -> {
          delegate.hook = () -> {};
          saver.start();
          // The save waits for the delegate
          await().until(() -> saver.getState() == Thread.State.TIMED_WAITING);
        };

    // The first to end a turn
    GameTestUtils.runStepsUntil(game, "russianEndTurn");
    saver.join();

    final GameData loaded = GameDataManager.loadGame(save).orElseThrow();
    assertThat(loaded.getSequence().getStep().getName())
        .isEqualTo(gameData.getSequence().getStep().getName())
        .isNotEqualTo("russianEndTurn");
  }
}
