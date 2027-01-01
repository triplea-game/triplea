package games.strategy.engine.history;

import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.Change;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameDataUtils;
import games.strategy.triplea.Constants;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import javax.swing.tree.TreeNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Moves through the history of a two-round game in which canada starts with 5 infantry:
 *
 * <pre>
 * Round 1
 *   Bush moves
 *     "one lands"     canada has 6
 *     "two land"      canada has 8
 *   Chretian moves
 *     "four land"     canada has 12
 * Round 2
 *   Bush moves
 *     "canada falls"  canada has 12, owned by bush
 * </pre>
 */
class HistoryTest {
  private final GameData gameData = TestMapGameData.TEST.getGameData();
  private final History history = gameData.getHistory();
  private final HistoryWriter writer = history.getHistoryWriter();
  private final GamePlayer bush = gameData.getPlayerList().getPlayerId("bush");
  private final GamePlayer chretian = gameData.getPlayerList().getPlayerId("chretian");
  private final Territory canada = territory("canada", gameData);

  private HistoryNode oneLands;
  private HistoryNode twoLand;
  private HistoryNode fourLand;
  private HistoryNode canadaFalls;

  @BeforeEach
  void playTwoRounds() {
    writer.startNextRound(1);
    writer.startNextStep("usMove", "move", bush, "Bush moves");
    oneLands = playEvent("one lands", addInfantry(1));
    twoLand = playEvent("two land", addInfantry(2));
    writer.startNextStep("canMove", "move", chretian, "Chretian moves");
    fourLand = playEvent("four land", addInfantry(4));
    writer.startNextRound(2);
    writer.startNextStep("usMove", "move", bush, "Bush moves");
    canadaFalls = playEvent("canada falls", ChangeFactory.changeOwner(canada, bush));
  }

  private Change addInfantry(final int count) {
    final List<Unit> infantry =
        gameData
            .getUnitTypeList()
            .getUnitTypeOrThrow(Constants.UNIT_TYPE_INF)
            .create(count, chretian);
    return ChangeFactory.addUnits(canada, infantry);
  }

  /** Changes the game and records it, as a running game does. */
  private HistoryNode playEvent(final String title, final Change change) {
    writer.startEvent(title);
    gameData.performChange(change);
    writer.addChange(change);
    return history.getLastNode();
  }

  @Test
  void goingToAnEventShowsTheGameRightAfterIt() {
    history.enableSeeking(null);

    history.gotoNode(oneLands);
    assertThat(canada.getUnits()).hasSize(6);
    assertThat(canada.getOwner()).isEqualTo(chretian);

    history.gotoNode(fourLand);
    assertThat(canada.getUnits()).hasSize(12);
    assertThat(canada.getOwner()).isEqualTo(chretian);

    history.gotoNode(twoLand);
    assertThat(canada.getUnits()).hasSize(8);
  }

  @Test
  void goingToTheRootShowsTheGameBeforeAnythingHappened() {
    history.enableSeeking(null);

    history.gotoNode((HistoryNode) history.getRoot());

    assertThat(canada.getUnits()).hasSize(5);
    assertThat(canada.getOwner()).isEqualTo(chretian);
  }

  @Test
  void goingBackAndThenToTheEndRestoresTheCurrentGame() {
    final List<Unit> unitsNow = List.copyOf(canada.getUnits());
    history.enableSeeking(null);

    history.gotoNode((HistoryNode) history.getRoot());
    history.gotoNode(history.getLastNode());

    assertThat(canada.getUnits()).containsExactlyInAnyOrderElementsOf(unitsNow);
    assertThat(canada.getOwner()).isEqualTo(bush);
  }

  @Test
  void goingToAFinishedStepShowsTheGameAtTheEndOfThatStep() {
    history.enableSeeking(null);

    history.gotoNode((HistoryNode) oneLands.getParent());

    assertThat(canada.getUnits()).hasSize(8);
  }

  @Test
  void goingToAStepThatIsStillBeingPlayedShowsTheCurrentGame() {
    history.enableSeeking(null);
    history.gotoNode(oneLands);

    history.gotoNode((HistoryNode) canadaFalls.getParent());

    assertThat(canada.getUnits()).hasSize(12);
    assertThat(canada.getOwner()).isEqualTo(bush);
  }

  @Test
  void goingToADetailOfAnEventShowsTheGameRightAfterThatEvent() {
    writer.startEvent("battle");
    writer.addChildToEvent(new EventChild("dice rolled", null));
    final HistoryNode diceRolled = history.getLastNode();
    playEvent("one more lands", addInfantry(1));
    history.enableSeeking(null);

    history.gotoNode(diceRolled);

    assertThat(canada.getUnits()).hasSize(12);
  }

  @Test
  void currentPlayerIsThePlayerOfTheEventBeingViewed() {
    history.enableSeeking(null);
    assertThat(history.getCurrentPlayer()).contains(bush);

    history.gotoStartOfNode(fourLand);
    assertThat(history.getCurrentPlayer()).contains(chretian);

    history.gotoStartOfNode(twoLand);
    assertThat(history.getCurrentPlayer()).contains(bush);
  }

  /**
   * The board is the same as at the last event before the step, but it is the next player's turn.
   */
  @Test
  void currentPlayerAtTheStartOfAStepIsThePlayerOfThatStep() {
    history.enableSeeking(null);
    final HistoryNode chretianMoves = (HistoryNode) fourLand.getParent();

    history.gotoStartOfNode(chretianMoves);

    assertThat(canada.getUnits()).hasSize(8);
    assertThat(history.getCurrentPlayer()).contains(chretian);
  }

  @Test
  void currentPlayerAtTheStartOfARoundIsThePlayerOfItsFirstStep() {
    history.enableSeeking(null);
    final HistoryNode roundTwo = (HistoryNode) canadaFalls.getParent().getParent();

    history.gotoStartOfNode(roundTwo);

    assertThat(canada.getOwner()).isEqualTo(chretian);
    assertThat(history.getCurrentPlayer()).contains(bush);
  }

  @Test
  void currentPlayerOfARunningGameIsThePlayerOfTheLatestStep() {
    assertThat(history.getCurrentPlayer()).contains(bush);

    writer.startNextStep("canMove", "move", chretian, "Chretian moves");
    assertThat(history.getCurrentPlayer()).contains(chretian);

    writer.startEvent("nothing happens");
    writer.startNextRound(3);
    assertThat(history.getCurrentPlayer()).contains(chretian);
  }

  @Test
  void historyWithoutStepsHasNoCurrentPlayer() {
    assertThat(new GameData().getHistory().getCurrentPlayer()).isEmpty();
  }

  @Test
  void changesMadeWhileViewingThePastAppearOnlyAfterReturningToTheEnd() {
    history.enableSeeking(null);
    history.gotoNode(oneLands);

    writer.startEvent("three land");
    writer.addChange(addInfantry(3));
    assertThat(canada.getUnits()).hasSize(6);

    history.gotoNode(history.getLastNode());
    assertThat(canada.getUnits()).hasSize(15);
  }

  @Test
  void changesMadeWhileViewingTheEndAppearAtOnce() {
    history.enableSeeking(null);

    writer.startEvent("three land");
    writer.addChange(addInfantry(3));

    assertThat(canada.getUnits()).hasSize(15);
  }

  @Test
  void nearestLeafOfARoundIsTheLastEventBeforeTheRound() {
    final HistoryNode roundTwo = (HistoryNode) canadaFalls.getParent().getParent();

    assertThat(history.getNearestLeafAtOrBefore(roundTwo)).contains(fourLand);
    assertThat(history.getNearestLeafAtOrBefore(twoLand)).contains(twoLand);
    assertThat(history.getNearestLeafAtOrBefore((HistoryNode) history.getRoot())).isEmpty();
  }

  @Test
  void removingLaterHistoryLeavesTheGameAndItsHistoryAtThatEvent() {
    history.enableSeeking(null);

    history.removeAllHistoryAfterNode(twoLand);

    assertThat(canada.getUnits()).hasSize(8);
    assertThat(canada.getOwner()).isEqualTo(chretian);
    assertThat(history.getLastNode()).isSameAs(twoLand);
    history.gotoNode(oneLands);
    history.gotoNode(history.getLastNode());
    assertThat(canada.getUnits()).hasSize(8);
  }

  /** The history view and "save game at this point" both work on copies of the running game. */
  @Test
  void savingFromAnEarlierEventKeepsTheGameUpToThatEvent() {
    final GameData viewed = GameDataUtils.cloneGameDataKeepSameHistory(gameData, true);
    final HistoryNode viewedTwoLand =
        (HistoryNode)
            ((HistoryNode) viewed.getHistory().getRoot()).getChildAt(0).getChildAt(0).getChildAt(1);
    viewed.getHistory().gotoNode(viewedTwoLand);

    final GameData saved =
        GameDataUtils.cloneGameData(
                viewed,
                GameDataManager.Options.builder()
                    .withHistoryCopyMode(GameDataManager.Options.HistoryCopyMode.DEEP)
                    .withDelegates(true)
                    .build())
            .orElseThrow();
    saved.getHistory().removeAllHistoryAfterNode(viewedTwoLand);

    assertThat(territory("canada", saved).getUnits()).hasSize(8);
    assertThat(saved.getHistory().getLastNode()).hasToString("two land");
    assertThat(saved.getHistory().getCurrentPlayer()).contains(bush);
    assertThat(canada.getUnits()).as("the running game is untouched").hasSize(12);
  }

  /**
   * The UI asks for the current player on the event thread, while the game thread starts the next
   * round. Starting a round removes the last step if nothing happened in it.
   */
  @Test
  void modernHistoryHasTheUnitsThatPlayerHeldAtTheTimeOfTheEvent() {
    final List<Unit> units = List.copyOf(chretian.getUnits());
    assertThat(units).isNotEmpty();
    writer.startEvent("units were not placed");
    writer.setRenderingData(chretian.getUnits());
    final Change change = ChangeFactory.removeUnits(chretian, units);
    gameData.performChange(change);
    writer.addChange(change);

    final History modern = history.modernize();

    assertThat(((Event) modern.getLastNode()).getRenderingData()).isEqualTo(units);
    assertThat(chretian.getUnits()).as("the game is at its end again").isEmpty();
  }

  @Test
  void currentPlayerCanBeReadWhileGameThreadRemovesAnEmptyStep() throws Exception {
    writer.startNextStep("canMove", "move", chretian, "Chretian moves");
    final Thread gameThread = new Thread(() -> writer.startNextRound(3));
    history.setRoot(
        new RootWithHookOnLastChild(
            (HistoryNode) history.getRoot(), () -> startAndAwaitFinishedOrBlocked(gameThread)));

    assertThat(history.getCurrentPlayer()).contains(chretian);

    gameThread.join();
    assertThat(history.getLastNode()).isInstanceOf(Round.class);
  }

  /**
   * Opening the history view redraws the map on a thread of its own, which holds the read lock and
   * asks for the current player.
   */
  @Test
  void currentPlayerCanBeReadWhileSeekingWaitsForTheMapToBeDrawn() throws Exception {
    final Thread eventThread = new Thread(() -> history.enableSeeking(null));
    try (GameData.Unlocker ignored = gameData.acquireReadLock()) {
      startAndAwaitFinishedOrBlocked(eventThread);

      assertThat(history.getCurrentPlayer()).contains(bush);
    }
    eventThread.join();
  }

  private static void startAndAwaitFinishedOrBlocked(final Thread thread) {
    thread.start();
    while (thread.getState() != Thread.State.WAITING
        && thread.getState() != Thread.State.TERMINATED) {
      Thread.onSpinWait();
    }
  }

  /** Runs the hook once, when the last round has been looked up but not yet its last step. */
  private static final class RootWithHookOnLastChild extends RootHistoryNode {
    private static final long serialVersionUID = 1L;
    private transient Runnable hook;

    RootWithHookOnLastChild(final HistoryNode root, final Runnable hook) {
      super("Game History");
      while (root.getChildCount() > 0) {
        add((HistoryNode) root.getFirstChild());
      }
      this.hook = hook;
    }

    @Override
    public TreeNode getLastChild() {
      final TreeNode lastChild = super.getLastChild();
      final Runnable pendingHook = hook;
      hook = null;
      if (pendingHook != null) {
        pendingHook.run();
      }
      return lastChild;
    }
  }
}
