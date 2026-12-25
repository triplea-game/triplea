package games.strategy.triplea.ai.pro;

import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.unitType;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.MutableProperty;
import games.strategy.engine.player.PlayerBridge;
import games.strategy.triplea.Constants;
import games.strategy.triplea.attachments.PlayerAttachment;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Iterator;
import java.util.List;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.sonatype.goodies.prefs.memory.MemoryPreferences;

class ProBidPlannerTest {

  @Test
  void bundlesAreMultisetsOfUpToThreeWithinBudget() {
    final List<List<Integer>> bundles = ProBidPlanner.bundles(List.of(3, 4), cost -> cost, 9);

    assertEquals(
        List.of(
            List.of(3), List.of(3, 3), List.of(3, 3, 3), List.of(3, 4), List.of(4), List.of(4, 4)),
        bundles);
  }

  @Test
  void bundlesAreEmptyWhenNothingFitsBudget() {
    assertEquals(List.of(), ProBidPlanner.bundles(List.of(3, 4), cost -> cost, 2));
  }

  @Test
  void clampSwingCapsCalculatorEarlyExits() {
    assertEquals(200.0, ProBidPlanner.clampSwing(999));
    assertEquals(-200.0, ProBidPlanner.clampSwing(-999));
    assertEquals(12.5, ProBidPlanner.clampSwing(12.5));
  }

  @Test
  void capitalWhoseCaptureKeepsItsIncomeIsValuedForProductionOnly()
      throws MutableProperty.InvalidValueException {
    final GameData data = TestMapGameData.LHTR.getGameData();
    final PlayerAttachment pa =
        new PlayerAttachment(Constants.PLAYER_ATTACHMENT_NAME, germans(data), data);
    pa.getPropertyOrThrow("retainCapitalProduceNumber").setValue(0);
    germans(data).addAttachment(Constants.PLAYER_ATTACHMENT_NAME, pa);

    assertThat(ProBidPlanner.value(territory("Germany", data))).isEqualTo(3 * 10);
  }

  /**
   * The Russians' bid search on Revised normally checks several bundles by simulation, each taking
   * seconds; on a big map the whole search took minutes. The clock here reaches the limit right
   * after the search starts, so only the first simulation runs and no bundle gets checked.
   */
  @Test
  void leavesTheBidToTheStockLogicWhenTimeRunsOutBeforeAnyBundleIsChecked() {
    final GameData data = TestMapGameData.REVISED.getGameData();
    final GamePlayer russians = russians(data);
    advanceToStep(newDelegateBridge(russians), "russianBid");
    final PlayerBridge playerBridge = mock(PlayerBridge.class);
    when(playerBridge.getGameData()).thenReturn(data);
    ClientSetting.setPreferences(new MemoryPreferences());
    final ProAi beta = new ProAi("Russians", "Test Player Label", true);
    beta.initialize(playerBridge, russians);
    final Iterator<Long> clock =
        LongStream.concat(
                LongStream.of(0), LongStream.generate(() -> ProBidPlanner.TIME_LIMIT.toNanos()))
            .iterator();

    final List<ProBidPlanner.Placement> plan;
    try {
      beta.initializeData();
      beta.prepareData(data);
      plan =
          new ProBidPlanner(
                  beta, beta.getProData(), beta.getCalc(), new ProCombatMoveAi(beta), clock::next)
              .plan(data, russians, 9);
    } finally {
      // The battle calculator is shared by every ProAi; leave no game data behind for other tests.
      beta.stopGame();
    }

    assertThat(plan).isEmpty();
  }

  @Test
  void simulationIdentifiesEachOfTwoIdenticalBidUnits() {
    assertThat(simulateBidOfTwoInfantry(TestMapGameData.LHTR.getGameData()).ids()).hasSize(2);
  }

  @Test
  void simulatesTheCombatMoveWhenAllStepsHaveTheSameDisplayName() {
    final GameData data = TestMapGameData.LHTR.getGameData();
    AbstractProAiReplayTest.giveAllStepsTheSameDisplayName(data);

    assertThat(simulateBidOfTwoInfantry(data).ids()).hasSize(2);
  }

  private static ProBidPlanner.SimResult simulateBidOfTwoInfantry(final GameData data) {
    ClientSetting.setPreferences(new MemoryPreferences());
    final PlayerBridge playerBridge = mock(PlayerBridge.class);
    when(playerBridge.getGameData()).thenReturn(data);
    final ProAi ai = new ProAi("Russians", "Hard Beta (AI)", true);
    ai.initialize(playerBridge, russians(data));
    ai.initializeData();
    final GameStep combatMove =
        data.getSequence().getSteps().stream()
            .filter(step -> step.getName().equals("russianCombatMove"))
            .findAny()
            .orElseThrow();
    final ProBidPlanner.Placement infantry =
        new ProBidPlanner.Placement(
            territory("Caucasus", data),
            unitType("infantry", data),
            territory("Ukraine S.S.R.", data),
            true);

    try {
      return new ProBidPlanner(ai, ai.getProData(), ai.getCalc(), new ProCombatMoveAi(ai))
          .simulate(data, russians(data), combatMove, List.of(infantry, infantry));
    } finally {
      // The battle calculator is shared by every ProAi; leave no game data behind for other tests.
      ai.stopGame();
    }
  }
}
