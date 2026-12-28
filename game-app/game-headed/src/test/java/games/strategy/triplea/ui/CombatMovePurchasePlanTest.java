package games.strategy.triplea.ui;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.CombatMovePurchase;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.PurchaseDelegate;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.triplea.java.collections.IntegerMap;

final class CombatMovePurchasePlanTest {
  private final GameData data = TestMapGameData.WW2V3_1941.getGameData();
  private final GamePlayer germans = data.getPlayerList().getPlayerId("Germans");
  private final CombatMovePurchasePlan plan = new CombatMovePurchasePlan();
  private final IntegerMap<ProductionRule> twoOfFirstRule = new IntegerMap<>();

  @BeforeEach
  void setUp() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    twoOfFirstRule.put(germans.getProductionFrontier().getRules().get(0), 2);
  }

  private void goToStep(final String stepName) {
    while (!data.getSequence().getStep().getName().equals(stepName)) {
      data.getSequence().next();
    }
  }

  private PurchaseDelegate purchaseDelegate() {
    return (PurchaseDelegate) data.getDelegate("purchase");
  }

  @Test
  void planMadeDuringCombatMoveIsBoughtAtThePurchaseStepOnce() {
    goToStep("germanCombatMove");
    plan.setForCombatMove(data, germans, twoOfFirstRule);
    assertThat(plan.getForCombatMove(data, germans)).isEqualTo(twoOfFirstRule);

    goToStep("germanCombatPurchase");

    assertThat(plan.takeForPurchaseStep(data, germans)).contains(twoOfFirstRule);
    assertThat(plan.takeForPurchaseStep(data, germans)).isEmpty();
    assertThat(purchaseDelegate().getPendingProductionRules()).isNull();
  }

  @Test
  void emptyPlanShowsThePurchaseScreenInstead() {
    goToStep("germanCombatMove");
    plan.setForCombatMove(data, germans, new IntegerMap<>());
    goToStep("germanCombatPurchase");

    assertThat(plan.takeForPurchaseStep(data, germans)).isEmpty();
  }

  @Test
  void planIsKeptOnTheDelegateForSaveGames() {
    goToStep("germanCombatMove");
    plan.setForCombatMove(data, germans, twoOfFirstRule);

    assertThat(purchaseDelegate().getPendingProductionRules()).isEqualTo(twoOfFirstRule);

    // a client that just loaded the game has no plan of its own
    final CombatMovePurchasePlan afterLoad = new CombatMovePurchasePlan();
    assertThat(afterLoad.getForCombatMove(data, germans)).isEqualTo(twoOfFirstRule);
    goToStep("germanCombatPurchase");
    assertThat(afterLoad.takeForPurchaseStep(data, germans)).contains(twoOfFirstRule);
  }

  @Test
  void planFromAnEarlierRoundIsNotUsed() {
    goToStep("germanCombatMove");
    plan.setForCombatMove(data, germans, twoOfFirstRule);

    // the purchase step was skipped, so the plan was never bought; go to the next round
    goToStep("germanEndTurn");
    data.getSequence().next();
    goToStep("germanCombatMove");

    assertThat(plan.getForCombatMove(data, germans).totalValues()).isZero();
    goToStep("germanCombatPurchase");
    assertThat(plan.takeForPurchaseStep(data, germans)).isEmpty();
  }

  @Test
  void nothingIsTakenInTheNormalPurchaseStep() {
    goToStep("germanPurchase");
    purchaseDelegate().setPendingProductionRules(twoOfFirstRule);

    assertThat(plan.takeForPurchaseStep(data, germans)).isEmpty();
  }

  @Test
  void unitsPickedInTheNormalPurchaseStepDoNotLowerWhatRepairsCanUse() {
    goToStep("germanPurchase");
    purchaseDelegate().setPendingProductionRules(twoOfFirstRule);

    assertThat(CombatMovePurchasePlan.costOfUnitsPlannedBeforeRepairs(data).totalValues()).isZero();
  }

  @Test
  void unitsPlannedDuringCombatMoveLowerWhatRepairsCanUse() {
    goToStep("germanCombatMove");
    plan.setForCombatMove(data, germans, twoOfFirstRule);
    goToStep("germanCombatPurchase");

    assertThat(CombatMovePurchasePlan.costOfUnitsPlannedBeforeRepairs(data))
        .isEqualTo(CombatMovePurchase.costOf(twoOfFirstRule));
  }

  @Test
  void unitsPickedBeforeRepairsAreTrimmedToWhatIsLeft() {
    goToStep("germanPurchase");
    final ProductionRule rule = germans.getProductionFrontier().getRules().get(0);
    final IntegerMap<ProductionRule> five = new IntegerMap<>();
    five.put(rule, 5);
    purchaseDelegate().setPendingProductionRules(five);
    final var pus = data.getResourceList().getResourceOrThrow("PUs");
    final int cost = rule.getCosts().getInt(pus);
    germans.getResources().removeResourceUpTo(pus, germans.getResources().getQuantity(pus));
    germans.getResources().addResource(pus, cost * 3);

    CombatMovePurchasePlan.fitPendingOfCurrentStepToResources(data, germans);

    assertThat(purchaseDelegate().getPendingProductionRules().getInt(rule)).isEqualTo(3);
  }

  @Test
  void repairPlannedDuringCombatMoveIsTakenOnceAtThePurchaseStep() {
    final Map<Unit, IntegerMap<RepairRule>> repair = Map.of(germanFactory(), oneRepair());
    goToStep("germanCombatMove");
    plan.setRepairForCombatMove(data, germans, repair);
    plan.setForCombatMove(data, germans, twoOfFirstRule);
    assertThat(plan.getRepairForCombatMove(data, germans)).isEqualTo(repair);

    goToStep("germanCombatPurchase");

    assertThat(plan.takeRepairForPurchaseStep(data, germans)).contains(repair);
    assertThat(plan.takeRepairForPurchaseStep(data, germans)).isEmpty();
    assertThat(plan.takeForPurchaseStep(data, germans)).contains(twoOfFirstRule);
  }

  @Test
  void choosingNoRepairDuringCombatMoveIsRemembered() {
    goToStep("germanCombatMove");
    plan.setRepairForCombatMove(data, germans, Map.of());
    goToStep("germanCombatPurchase");

    assertThat(plan.takeRepairForPurchaseStep(data, germans)).contains(Map.of());
  }

  @Test
  void repairPlanIsKeptInASaveGame() {
    final Map<Unit, IntegerMap<RepairRule>> repair = Map.of(germanFactory(), oneRepair());
    goToStep("germanCombatMove");
    plan.setRepairForCombatMove(data, germans, repair);
    plan.setForCombatMove(data, germans, twoOfFirstRule);

    assertThat(purchaseDelegate().getPendingRepairs()).isEqualTo(repair);
    final CombatMovePurchasePlan afterLoad = new CombatMovePurchasePlan();
    assertThat(afterLoad.getRepairForCombatMove(data, germans)).isEqualTo(repair);
    assertThat(afterLoad.getForCombatMove(data, germans)).isEqualTo(twoOfFirstRule);
    goToStep("germanCombatPurchase");
    assertThat(afterLoad.hasPlanForPurchaseStep(data, germans)).isTrue();
    assertThat(afterLoad.takeRepairForPurchaseStep(data, germans)).contains(repair);
    assertThat(purchaseDelegate().getPendingRepairs()).isNull();
    assertThat(afterLoad.takeRepairForPurchaseStep(data, germans)).isEmpty();
  }

  @Test
  void repairTabIsShownFirstOnlyTheFirstTimeInATurn() {
    goToStep("germanCombatMove");
    assertThat(plan.startOnRepairTab(data, germans)).isTrue();

    plan.setForCombatMove(data, germans, twoOfFirstRule);
    plan.rememberTab(false);
    assertThat(plan.startOnRepairTab(data, germans)).isFalse();

    plan.rememberTab(true);
    assertThat(plan.startOnRepairTab(data, germans)).isTrue();
  }

  @Test
  void repairTabIsShownFirstAgainNextRound() {
    goToStep("germanCombatMove");
    plan.setForCombatMove(data, germans, twoOfFirstRule);
    plan.rememberTab(false);

    goToStep("germanEndTurn");
    data.getSequence().next();
    goToStep("germanCombatMove");

    assertThat(plan.startOnRepairTab(data, germans)).isTrue();
  }

  @Test
  void noRepairIsTakenWhenNoneWasPlanned() {
    goToStep("germanCombatPurchase");

    assertThat(plan.takeRepairForPurchaseStep(data, germans)).isEmpty();
  }

  private Unit germanFactory() {
    return data.getMap().getTerritoryOrThrow("Germany").getUnitCollection().stream()
        .filter(Matches.unitCanProduceUnits())
        .findFirst()
        .orElseThrow();
  }

  private IntegerMap<RepairRule> oneRepair() {
    final IntegerMap<RepairRule> rules = new IntegerMap<>();
    rules.put(germans.getRepairFrontier().getRules().get(0), 1);
    return rules;
  }

  @Test
  void unitsPickedInTheSkippedPurchaseStepAreKept() {
    goToStep("germanPurchase");
    purchaseDelegate().setPendingProductionRules(twoOfFirstRule);

    plan.carryOverFromNormalPurchaseStep(data, germans);
    purchaseDelegate().setPendingProductionRules(null); // the purchase step ends
    goToStep("germanCombatMove");

    assertThat(plan.getForCombatMove(data, germans)).isEqualTo(twoOfFirstRule);
    plan.keepInSaveGame(data, germans);
    assertThat(purchaseDelegate().getPendingProductionRules()).isEqualTo(twoOfFirstRule);
    goToStep("germanCombatPurchase");
    assertThat(plan.takeForPurchaseStep(data, germans)).contains(twoOfFirstRule);
  }

  @Test
  void carryingOverDoesNotReplaceAPlanMadeThisTurn() {
    final IntegerMap<ProductionRule> oneOfFirstRule = new IntegerMap<>();
    oneOfFirstRule.put(germans.getProductionFrontier().getRules().get(0), 1);
    goToStep("germanPurchase");
    plan.setForCombatMove(data, germans, oneOfFirstRule);
    purchaseDelegate().setPendingProductionRules(twoOfFirstRule);

    plan.carryOverFromNormalPurchaseStep(data, germans);

    assertThat(plan.getForCombatMove(data, germans)).isEqualTo(oneOfFirstRule);
  }

  @Test
  void planKeptInASaveGameIsFoundAtThePurchaseStep() {
    goToStep("germanCombatMove");
    plan.setForCombatMove(data, germans, twoOfFirstRule);
    goToStep("germanCombatPurchase");

    // a client that just loaded the game, maybe with the setting turned off
    assertThat(new CombatMovePurchasePlan().hasPlanForPurchaseStep(data, germans)).isTrue();
    assertThat(plan.hasPlanForPurchaseStep(data, germans)).isTrue();
  }

  @Test
  void repairPlanAloneIsAPlanForThePurchaseStep() {
    goToStep("germanCombatMove");
    plan.setRepairForCombatMove(data, germans, Map.of(germanFactory(), oneRepair()));
    goToStep("germanCombatPurchase");

    assertThat(plan.hasPlanForPurchaseStep(data, germans)).isTrue();
  }

  @Test
  void noPlanForThePurchaseStepWhenNothingWasPlanned() {
    goToStep("germanCombatMove");
    plan.setForCombatMove(data, germans, new IntegerMap<>());
    goToStep("germanCombatPurchase");

    assertThat(plan.hasPlanForPurchaseStep(data, germans)).isFalse();
  }

  @Test
  void noPlanForThePurchaseStepOutsideThatStep() {
    goToStep("germanPurchase");
    purchaseDelegate().setPendingProductionRules(twoOfFirstRule);

    assertThat(plan.hasPlanForPurchaseStep(data, germans)).isFalse();
  }

  @Test
  void unitsPickedInASavedNormalPurchaseStepAreKeptAfterLoading() {
    goToStep("germanPurchase");
    purchaseDelegate().setPendingProductionRules(twoOfFirstRule); // as loaded from the save
    final CombatMovePurchasePlan afterLoad = new CombatMovePurchasePlan();

    afterLoad.carryOverFromNormalPurchaseStep(data, germans);
    purchaseDelegate().setPendingProductionRules(null); // the skipped purchase step ends
    goToStep("germanCombatMove");
    afterLoad.keepInSaveGame(data, germans);

    assertThat(afterLoad.getForCombatMove(data, germans)).isEqualTo(twoOfFirstRule);
    goToStep("germanCombatPurchase");
    assertThat(afterLoad.takeForPurchaseStep(data, germans)).contains(twoOfFirstRule);
  }

  @Test
  void nothingIsCarriedOverWhenNothingWasPicked() {
    goToStep("germanPurchase");

    plan.carryOverFromNormalPurchaseStep(data, germans);
    goToStep("germanCombatMove");

    assertThat(plan.getForCombatMove(data, germans).totalValues()).isZero();
  }
}
