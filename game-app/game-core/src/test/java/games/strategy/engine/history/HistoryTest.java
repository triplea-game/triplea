package games.strategy.engine.history;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import java.util.Enumeration;
import javax.swing.tree.TreeNode;
import org.junit.jupiter.api.Test;

final class HistoryTest {
  private final GameData gameData = new GameData();
  private final GamePlayer germans = new GamePlayer("Germans", gameData);
  private final GamePlayer russians = new GamePlayer("Russians", gameData);
  private final History history = gameData.getHistory();
  private final HistoryWriter historyWriter = history.getHistoryWriter();

  /**
   * The UI asks for the current player on the event thread, while the game thread starts the next
   * round. Starting a round removes the last step if nothing happened in it.
   */
  @Test
  void currentPlayerCanBeReadWhileGameThreadRemovesAnEmptyStep() throws Exception {
    final Thread gameThread = new Thread(() -> historyWriter.startNextRound(2));
    history.setRoot(
        new RootWithHookBeforeEmptyStep(() -> startAndAwaitFinishedOrBlocked(gameThread)));
    historyWriter.startNextRound(1);
    historyWriter.startNextStep("russiansPlace", "place", russians, "Place Units");
    historyWriter.startEvent("Russians place 1 infantry");
    historyWriter.startNextStep("germansPlace", "place", germans, "Place Units");

    assertThat(history.getCurrentPlayer()).contains(germans);

    gameThread.join();
    assertThat(history.getLastNode()).isInstanceOf(Round.class);
  }

  private static void startAndAwaitFinishedOrBlocked(final Thread thread) {
    thread.start();
    while (thread.getState() != Thread.State.WAITING
        && thread.getState() != Thread.State.TERMINATED) {
      Thread.onSpinWait();
    }
  }

  /** Runs the hook once a walk has seen that a node follows the event, but not yet fetched it. */
  private static final class RootWithHookBeforeEmptyStep extends RootHistoryNode {
    private static final long serialVersionUID = 1L;
    private final transient Runnable hook;

    RootWithHookBeforeEmptyStep(final Runnable hook) {
      super("Game History");
      this.hook = hook;
    }

    @Override
    public Enumeration<TreeNode> preorderEnumeration() {
      final Enumeration<TreeNode> nodes = super.preorderEnumeration();
      return new Enumeration<>() {
        private TreeNode lastNode;

        @Override
        public boolean hasMoreElements() {
          final boolean hasMoreElements = nodes.hasMoreElements();
          if (lastNode instanceof Event) {
            hook.run();
          }
          return hasMoreElements;
        }

        @Override
        public TreeNode nextElement() {
          lastNode = nodes.nextElement();
          return lastNode;
        }
      };
    }
  }
}
