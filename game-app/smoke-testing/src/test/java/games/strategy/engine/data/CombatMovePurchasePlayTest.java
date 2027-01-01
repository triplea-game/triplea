package games.strategy.engine.data;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.framework.ServerGame;
import games.strategy.engine.framework.startup.ui.PlayerTypes;
import games.strategy.engine.player.Player;
import games.strategy.triplea.ai.weak.WeakAi;
import games.strategy.triplea.delegate.CombatMovePurchase;
import games.strategy.triplea.delegate.remote.IPurchaseDelegate;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.triplea.java.collections.IntegerMap;

class CombatMovePurchasePlayTest {

  /**
   * Plays like the Easy AI, but leaves its purchase for after combat move whenever the game allows
   * it.
   */
  private static class BuysAfterCombatMove extends WeakAi {
    BuysAfterCombatMove(final String name) {
      super(name, "Buys after combat move");
    }

    @Override
    public void purchase(
        final boolean purchaseForBid,
        final int pusToSpend,
        final IPurchaseDelegate purchaseDelegate,
        final GameData data,
        final GamePlayer player) {
      if (CombatMovePurchase.canDeferCurrentPurchase(data, player)) {
        assertThat(purchaseDelegate.leavePurchaseForCombatMove()).isNull();
      } else {
        super.purchase(purchaseForBid, pusToSpend, purchaseDelegate, data, player);
      }
    }
  }

  private static final PlayerTypes.Type BUYS_AFTER_COMBAT_MOVE =
      new PlayerTypes.Type("Buys after combat move") {
        @Override
        public Player newPlayerWithName(final String name) {
          return new BuysAfterCombatMove(name);
        }
      };

  @BeforeAll
  static void setUp() throws IOException {
    GameTestUtils.setUp();
  }

  @Test
  void anAiThatBuysFirstLetsTheStepAfterCombatMovePass() throws Exception {
    final GameData data = GameTestUtils.loadGameData("WW2v3-1941.xml");
    CombatMovePurchase.addCombatMovePurchaseSteps(data);

    final ServerGame game = GameTestUtils.setUpGame(data, PlayerTypes.WEAK_AI);
    game.setStopGameOnDelegateExecutionStop(true);
    final Set<GamePlayer> boughtFirst = new HashSet<>();
    final Set<GamePlayer> passed = new HashSet<>();
    while (data.getSequence().getRound() <= 2 && !game.isGameOver()) {
      final GameStep step = data.getSequence().getStep();
      final GamePlayer player = step.getPlayerId();
      final IntegerMap<Resource> before =
          player == null ? null : player.getResources().getResourcesCopy();

      game.runNextStep();

      if (CombatMovePurchase.isCombatMovePurchaseStep(step)) {
        assertThat(player.getResources().getResourcesCopy()).as(step.getName()).isEqualTo(before);
        passed.add(player);
      } else if (step.getName().endsWith("Purchase")
          && !player.getResources().getResourcesCopy().equals(before)) {
        boughtFirst.add(player);
      }
    }
    game.stopGame();

    assertThat(passed).isNotEmpty();
    assertThat(boughtFirst).containsAll(passed);
  }

  @ParameterizedTest
  @CsvSource({"World_At_War.xml, Germans", "crazygs_ww1.xml, Germany"})
  void anAiBuysInTheMapsOwnStepWhereThePurchaseIsRightAfterAMove(
      final String xmlName, final String playerName) throws Exception {
    final GameData data = GameTestUtils.loadGameData(xmlName);
    final int steps = data.getSequence().size();
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    assertThat(data.getSequence().size()).isEqualTo(steps);

    final ServerGame game = GameTestUtils.setUpGame(data, PlayerTypes.WEAK_AI);
    game.setStopGameOnDelegateExecutionStop(true);
    final Set<GamePlayer> bought = new HashSet<>();
    while (data.getSequence().getRound() <= 1 && !game.isGameOver()) {
      final GameStep step = data.getSequence().getStep();
      final GamePlayer player = step.getPlayerId();
      final IntegerMap<Resource> before =
          player == null ? null : player.getResources().getResourcesCopy();

      game.runNextStep();

      if (CombatMovePurchase.isPlannedPurchaseStep(step)
          && !player.getResources().getResourcesCopy().equals(before)) {
        bought.add(player);
      }
    }
    game.stopGame();

    assertThat(bought).contains(data.getPlayerList().getPlayerId(playerName));
    assertThat(data.getSequence().size()).isEqualTo(steps);
  }

  @ParameterizedTest
  @ValueSource(strings = {"Rise_of_the_Axis.xml", "oztea_1942.xml"})
  void aGameWithThingsHappeningInBetweenPlaysWithPurchasesAfterCombatMove(final String xmlName)
      throws Exception {
    final GameData data = GameTestUtils.loadGameData(xmlName);
    CombatMovePurchase.addCombatMovePurchaseSteps(data);

    final ServerGame game = GameTestUtils.setUpGame(data, BUYS_AFTER_COMBAT_MOVE);
    game.setStopGameOnDelegateExecutionStop(true);
    final Set<GamePlayer> bought = new HashSet<>();
    while (data.getSequence().getRound() <= 3 && !game.isGameOver()) {
      final GameStep step = data.getSequence().getStep();
      final GamePlayer player = step.getPlayerId();
      final boolean leavesPurchase =
          player != null && CombatMovePurchase.canDeferCurrentPurchase(data, player);
      final boolean buys = CombatMovePurchase.isCombatMovePurchaseStep(step);
      final IntegerMap<Resource> before =
          player == null ? null : player.getResources().getResourcesCopy();

      game.runNextStep();

      if (leavesPurchase) {
        assertThat(player.getResources().getResourcesCopy()).as(step.getName()).isEqualTo(before);
      } else if (buys && !player.getResources().getResourcesCopy().equals(before)) {
        bought.add(player);
      }
    }
    game.stopGame();

    final Set<GamePlayer> canBuyLater = new HashSet<>();
    for (final GameStep step : data.getSequence().getSteps()) {
      if (CombatMovePurchase.isCombatMovePurchaseStep(step)) {
        canBuyLater.add(step.getPlayerId());
      }
    }
    assertThat(bought).isNotEmpty().isSubsetOf(canBuyLater);
  }
}
