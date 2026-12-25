package games.strategy.triplea.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.Territory;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameDataUtils;
import games.strategy.engine.framework.ServerGame;
import games.strategy.engine.framework.startup.launcher.LaunchAction;
import games.strategy.engine.history.HistoryNode;
import games.strategy.engine.history.HistoryWriter;
import games.strategy.engine.history.Step;
import games.strategy.engine.player.Player;
import games.strategy.net.LocalNoOpMessenger;
import games.strategy.net.Messengers;
import games.strategy.triplea.Constants;
import games.strategy.triplea.delegate.AbstractMoveDelegate;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.ui.TripleAFrame.ScrollStep;
import games.strategy.triplea.xml.TestMapGameData;
import java.awt.event.KeyEvent;
import java.util.Collections;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import javax.swing.tree.TreeNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Exercises the logic that needs no display: which point a save from history resumes at, and the
 * pure scroll math extracted from {@code ArrowKeyScroller}: the frame-interval clamp and the
 * sub-pixel residual accumulation that carries fractional pan velocity across frames. The timer,
 * key-event wiring, and refresh-rate lookup stay display-bound and are not covered here.
 */
final class TripleAFrameTest {

  // Tolerance for accumulated sub-pixel residuals, which are exact in binary only by luck.
  private static final double RESIDUAL_TOLERANCE = 1.0e-9;

  /** Picks a line of the history of a game that is in its second round. */
  @Nested
  final class GetGameDataForSave {
    private final GameData viewed = TestMapGameData.REVISED.getGameData();
    private final HistoryWriter writer = viewed.getHistory().getHistoryWriter();

    @BeforeEach
    void playIntoSecondRound() {
      writer.startNextRound(1);
      playStep("russianEndTurn");
      playStep("germanPurchase");
      writer.startNextRound(2);
      playStep("russianPurchase");
      viewed.getHistory().enableSeeking(null);
    }

    private void playStep(final String stepName) {
      final GameStep step = findStep(stepName);
      writer.startNextStep(
          stepName, step.getDelegate().getName(), step.getPlayerId(), step.getDisplayName());
      writer.startEvent("event of " + stepName);
    }

    private GameStep findStep(final String stepName) {
      return findStep(viewed, stepName);
    }

    private static GameStep findStep(final GameData gameData, final String stepName) {
      return StreamSupport.stream(gameData.getSequence().spliterator(), false)
          .filter(step -> step.getName().equals(stepName))
          .findAny()
          .orElseThrow();
    }

    private HistoryNode round(final int index) {
      return (HistoryNode) ((HistoryNode) viewed.getHistory().getRoot()).getChildAt(index);
    }

    @Test
    void pickedStepIsTheOneToPlay() {
      final GameData saved =
          TripleAFrame.getGameDataForSave(viewed, (HistoryNode) round(0).getChildAt(1))
              .orElseThrow();

      assertThat(saved.getSequence().getRound()).isEqualTo(1);
      assertThat(saved.getSequence().getStep().getName()).isEqualTo("germanPurchase");
    }

    @Test
    void pickedStepIsFoundWhenAnEarlierOneHasTheSameDisplayName() {
      final GameStep purchase = findStep("russianPurchase");
      viewed
          .getSequence()
          .addStep(
              new GameStep(
                  "russianSecondPurchase",
                  purchase.getDisplayName(),
                  purchase.getPlayerId(),
                  purchase.getDelegate(),
                  viewed,
                  new Properties()));
      playStep("russianSecondPurchase");

      final GameData saved =
          TripleAFrame.getGameDataForSave(viewed, (HistoryNode) round(1).getChildAt(1))
              .orElseThrow();

      assertThat(saved.getSequence().getStep().getName()).isEqualTo("russianSecondPurchase");
    }

    @Test
    void pickedRoundIsPlayedFromItsFirstStep() {
      final GameData saved = TripleAFrame.getGameDataForSave(viewed, round(1)).orElseThrow();

      assertThat(saved.getSequence().getRound()).isEqualTo(2);
      assertThat(saved.getSequence().getStepIndex()).isZero();
    }

    /** Battles that a combat move leads to are fought in a later step, from this tracker. */
    @Test
    void battleTrackerIsKeptBeforeTheFirstBattleStep() {
      final Territory conquered = viewed.getMap().getTerritoryOrThrow("Germany");
      AbstractMoveDelegate.getBattleTracker(viewed).getConquered().add(conquered);

      final GameData saved =
          TripleAFrame.getGameDataForSave(viewed, (HistoryNode) viewed.getHistory().getLastNode())
              .orElseThrow();

      assertThat(AbstractMoveDelegate.getBattleTracker(saved).getConquered())
          .containsExactly(conquered);
    }

    @Test
    void stepWithLimitedRunsHasUsedOnlyThoseBeforeThePickedLine() {
      final GameStep limited = findStep("russianPurchase");
      limited.incrementRunCount();
      limited.incrementRunCount();

      assertRunsOfRussianPurchaseMatchThePickedLine(limited);
    }

    /** The open history does not count the runs of a game that is played on. */
    @Test
    void stepWithLimitedRunsHasUsedThoseMadeWhileTheHistoryWasOpen() {
      assertRunsOfRussianPurchaseMatchThePickedLine(findStep("russianPurchase"));
    }

    private void assertRunsOfRussianPurchaseMatchThePickedLine(final GameStep limited) {
      limited.setMaxRunCount(2);
      playStep("germanPurchase");
      final HistoryNode secondRun = (HistoryNode) round(1).getChildAt(0);
      final HistoryNode stepAfterIt = (HistoryNode) round(1).getChildAt(1);

      final GameStep savedBeforeItsLastRun = savedRussianPurchase(secondRun);
      assertThat(savedBeforeItsLastRun.hasReachedMaxRunCount()).isFalse();
      savedBeforeItsLastRun.incrementRunCount();
      assertThat(savedBeforeItsLastRun.hasReachedMaxRunCount()).isTrue();
      assertThat(savedRussianPurchase(round(1)).hasReachedMaxRunCount()).isFalse();
      assertThat(savedRussianPurchase((HistoryNode) secondRun.getFirstChild()))
          .as("picked partway through its last run")
          .matches(GameStep::hasReachedMaxRunCount);
      assertThat(savedRussianPurchase(stepAfterIt).hasReachedMaxRunCount()).isTrue();
    }

    private GameStep savedRussianPurchase(final HistoryNode picked) {
      return findStep(
          TripleAFrame.getGameDataForSave(viewed, picked).orElseThrow(), "russianPurchase");
    }

    @Test
    void runningStepThatEndedWithoutEventsCannotBeSaved() {
      writer.startNextStep("step", "delegate", null, "step without events");
      final HistoryNode picked = viewed.getHistory().getLastNode();
      writer.startNextStep("next step", "delegate", null, "next step");

      assertThat(TripleAFrame.getGameDataForSave(viewed, picked)).isEmpty();
    }
  }

  /** Runs a game through its setup and a bid of 5 PUs, then loads a save from its history. */
  @Nested
  final class ResumeGameSavedFromHistory extends AbstractClientSettingTestCase {
    private static final String FIRST_STEP_AFTER_BIDS = "russianTech";

    private final GameData gameData = TestMapGameData.REVISED.getGameData();
    private final int startingPus = germanPus(gameData);

    @BeforeEach
    void runSetupAndBids() {
      gameData.getProperties().getEditablePropertiesByName().get("Germans bid").setValueIfValid(5);
      gameData.getProperties().set(Constants.TWO_HIT_BATTLESHIP_PROPERTY, false);
      runUntilAfterBids(gameData);
      assertThat(germanPus(gameData)).isEqualTo(startingPus + 5);
      assertThat(battleshipHitPoints(gameData)).isEqualTo(1);
    }

    @Test
    void setupAndBidsRunAgainWhenResumingBeforeThem() {
      final GameData resumed = saveAndLoad(history -> (HistoryNode) history.getChildAt(0));
      assertThat(germanPus(resumed)).isEqualTo(startingPus);
      assertThat(battleshipHitPoints(resumed)).isEqualTo(2);

      runUntilAfterBids(resumed);

      assertThat(germanPus(resumed)).isEqualTo(startingPus + 5);
      assertThat(battleshipHitPoints(resumed)).isEqualTo(1);
    }

    @Test
    void bidIsNotHandedOutTwiceWhenResumingRightAfterIt() {
      final GameData resumed = saveAndLoad(ResumeGameSavedFromHistory::lastEventOfGermanBid);

      runUntilAfterBids(resumed);

      assertThat(germanPus(resumed)).isEqualTo(startingPus + 5);
      assertThat(battleshipHitPoints(resumed)).isEqualTo(1);
    }

    private static HistoryNode lastEventOfGermanBid(final HistoryNode history) {
      return Collections.list(history.preorderEnumeration()).stream()
          .filter(node -> node instanceof Step step && step.getStepName().equals("germanBid"))
          .map(step -> (HistoryNode) ((HistoryNode) step).getLastChild())
          .findAny()
          .orElseThrow();
    }

    private GameData saveAndLoad(final Function<HistoryNode, TreeNode> pick) {
      final GameData viewed =
          GameDataUtils.cloneGameData(gameData, GameDataManager.Options.forSaveGame())
              .orElseThrow();
      viewed.getHistory().enableSeeking(null);
      final HistoryNode picked =
          (HistoryNode) pick.apply((HistoryNode) viewed.getHistory().getRoot());
      return GameDataUtils.cloneGameData(
              TripleAFrame.getGameDataForSave(viewed, picked).orElseThrow(),
              GameDataManager.Options.forSaveGame())
          .orElseThrow();
    }

    private static void runUntilAfterBids(final GameData gameData) {
      final Set<Player> players =
          gameData.getPlayerList().getPlayers().stream()
              .map(ResumeGameSavedFromHistory::newIdlePlayer)
              .collect(Collectors.toSet());
      final ServerGame game =
          new ServerGame(
              gameData,
              players,
              Map.of(),
              new Messengers(new LocalNoOpMessenger()),
              mock(LaunchAction.class));
      game.setDelegateAutosavesEnabled(false);
      game.setUpGameForRunningSteps();
      while (!gameData.getSequence().getStep().getName().equals(FIRST_STEP_AFTER_BIDS)) {
        game.runNextStep();
      }
    }

    private static Player newIdlePlayer(final GamePlayer gamePlayer) {
      final Player player = mock(Player.class);
      when(player.getName()).thenReturn(gamePlayer.getName());
      when(player.getGamePlayer()).thenReturn(gamePlayer);
      return player;
    }

    private static int germanPus(final GameData gameData) {
      return gameData
          .getPlayerList()
          .getPlayerId("Germans")
          .getResources()
          .getQuantity(Constants.PUS);
    }

    private static int battleshipHitPoints(final GameData gameData) {
      return gameData
          .getUnitTypeList()
          .getUnitTypeOrThrow(Constants.UNIT_TYPE_BATTLESHIP)
          .getUnitAttachment()
          .getHitPoints();
    }
  }

  @Nested
  final class ClampFrameIntervalMs {
    @Test
    void sixtyHertzRoundsAndClampsToSixteenMs() {
      // 1000/60 = 16.67 rounds to 17, clamped down to the 16 ms ceiling.
      assertEquals(16, TripleAFrame.clampFrameIntervalMs(60));
    }

    @Test
    void oneHundredTwentyHertzMapsToEightMs() {
      assertEquals(8, TripleAFrame.clampFrameIntervalMs(120));
    }

    @Test
    void oneHundredFortyFourHertzClampsToEightMsFloor() {
      // 1000/144 = 6.94 rounds to 7, raised to the 8 ms floor.
      assertEquals(8, TripleAFrame.clampFrameIntervalMs(144));
    }

    @Test
    void thirtyHertzClampsToSixteenMsCeiling() {
      assertEquals(16, TripleAFrame.clampFrameIntervalMs(30));
    }

    @Test
    void unknownRateFallsBackToOneHundredHertz() {
      // A non-positive rate stands in for an unknown/headless display; 1000/100 = 10 ms.
      assertEquals(10, TripleAFrame.clampFrameIntervalMs(0));
      assertEquals(10, TripleAFrame.clampFrameIntervalMs(-1));
    }
  }

  @Nested
  final class ComputeScrollStep {
    private static final double SUB_PIXEL_PER_TICK = 0.4;

    @Test
    void subPixelDistanceAccumulatesUntilItYieldsAWholeStep() {
      final Set<Integer> right = Set.of(KeyEvent.VK_RIGHT);

      final ScrollStep first = TripleAFrame.computeScrollStep(0, 0, SUB_PIXEL_PER_TICK, right);
      assertEquals(0, first.stepX());
      assertEquals(0.4, first.residualX(), RESIDUAL_TOLERANCE);

      final ScrollStep second =
          TripleAFrame.computeScrollStep(first.residualX(), 0, SUB_PIXEL_PER_TICK, right);
      assertEquals(0, second.stepX());
      assertEquals(0.8, second.residualX(), RESIDUAL_TOLERANCE);

      final ScrollStep third =
          TripleAFrame.computeScrollStep(second.residualX(), 0, SUB_PIXEL_PER_TICK, right);
      assertEquals(1, third.stepX());
      assertEquals(0.2, third.residualX(), RESIDUAL_TOLERANCE);
    }

    @Test
    void leftPanTruncatesWithSameMagnitudeAsRightPan() {
      // Guards the truncate-toward-zero direction: left and right must travel equal distance for
      // equal held time, or panning would be asymmetric.
      final Set<Integer> left = Set.of(KeyEvent.VK_LEFT);

      ScrollStep step = TripleAFrame.computeScrollStep(0, 0, SUB_PIXEL_PER_TICK, left);
      step = TripleAFrame.computeScrollStep(step.residualX(), 0, SUB_PIXEL_PER_TICK, left);
      step = TripleAFrame.computeScrollStep(step.residualX(), 0, SUB_PIXEL_PER_TICK, left);

      assertEquals(-1, step.stepX());
      assertEquals(-0.2, step.residualX(), RESIDUAL_TOLERANCE);
    }

    @Test
    void upPanTruncatesTowardNegativeYWithSameMagnitudeAsLeftPan() {
      // Guards the VK_UP -> negative-y mapping so vertical panning mirrors the horizontal sign
      // convention; without it only three of the four arrow directions have a direct sign check.
      final Set<Integer> up = Set.of(KeyEvent.VK_UP);

      ScrollStep step = TripleAFrame.computeScrollStep(0, 0, SUB_PIXEL_PER_TICK, up);
      step = TripleAFrame.computeScrollStep(0, step.residualY(), SUB_PIXEL_PER_TICK, up);
      step = TripleAFrame.computeScrollStep(0, step.residualY(), SUB_PIXEL_PER_TICK, up);

      assertEquals(-1, step.stepY());
      assertEquals(-0.2, step.residualY(), RESIDUAL_TOLERANCE);
    }

    @Test
    void diagonalAccumulatesEachAxisIndependently() {
      final ScrollStep step =
          TripleAFrame.computeScrollStep(0, 0, 1.5, Set.of(KeyEvent.VK_RIGHT, KeyEvent.VK_DOWN));

      assertEquals(1, step.stepX());
      assertEquals(1, step.stepY());
      assertEquals(0.5, step.residualX(), RESIDUAL_TOLERANCE);
      assertEquals(0.5, step.residualY(), RESIDUAL_TOLERANCE);
    }

    @Test
    void opposingKeysCancelToNoMotion() {
      final ScrollStep step =
          TripleAFrame.computeScrollStep(0, 0, 5.0, Set.of(KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT));

      assertEquals(0, step.stepX());
      assertEquals(0, step.residualX(), RESIDUAL_TOLERANCE);
    }
  }
}
