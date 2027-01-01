package games.strategy.engine.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import games.strategy.engine.delegate.IDelegate;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.ServerGame;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Properties;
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
    final GameSequence sequence = gameData.getSequence();
    final int lastIndex = sequence.size() - 1;
    sequence.addStep(
        new StepWithAction(
            sequence.getStep(lastIndex).getDelegate(),
            gameData,
            () -> {
              saver.start();
              // The save waits for the game to move on. If it didn't, it would be done here.
              await()
                  .until(
                      () ->
                          Set.of(Thread.State.TIMED_WAITING, Thread.State.TERMINATED)
                              .contains(saver.getState()));
            }));
    sequence.setStepIndex(lastIndex + 1);

    game.runNextStep();

    final GameData loaded = GameDataManager.loadGame(saving.get()).orElseThrow();
    assertThat(loaded.getSequence().getStepIndex()).isZero();
    assertThat(loaded.getSequence().getRound()).isEqualTo(2);
  }

  /** Does something after its delegate has ended and before the game moves on. */
  private static final class StepWithAction extends GameStep {
    private static final long serialVersionUID = 1L;

    private final transient Runnable action;

    StepWithAction(final IDelegate delegate, final GameData data, final Runnable action) {
      super("lastStep", "Last Step", null, delegate, data, new Properties());
      this.action = action;
    }

    @Override
    public void incrementRunCount() {
      super.incrementRunCount();
      action.run();
    }
  }
}
