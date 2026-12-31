package games.strategy.triplea.ui;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameSequence;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.triplea.Constants;
import games.strategy.triplea.delegate.CombatMovePurchase;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.PurchaseDelegate;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.ByteArrayInputStream;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.triplea.io.IoUtils;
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
  void capturedMoneyIsHeldBackOnlyInThePurchaseStepAfterCombatMove() {
    final IntegerMap<Resource> captured = new IntegerMap<>();
    captured.put(data.getResourceList().getResourceOrThrow(Constants.PUS), 30);
    purchaseDelegate().setGainedDuringCombatMove(captured);

    goToStep("germanPurchase");
    assertThat(CombatMovePurchasePlan.gainedDuringCombatMove(data).isEmpty()).isTrue();

    goToStep("germanCombatPurchase");
    assertThat(CombatMovePurchasePlan.gainedDuringCombatMove(data)).isEqualTo(captured);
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
  void noticesWhenSomethingHappensBetweenTheMoveAndThePurchase() {
    final Territory germany = data.getMap().getTerritoryOrThrow("Germany");
    final List<Unit> infantry =
        data.getUnitTypeList().getUnitTypeOrThrow("infantry").create(1, germans);
    goToStep("germanCombatMove");
    data.performChange(ChangeFactory.addUnits(germany, infantry));
    plan.rememberSituation(data, germans);
    // what the end of the move does itself
    data.performChange(ChangeFactory.markNoMovementChange(infantry));
    assertThat(plan.isSituationChangedSinceMove(data, germans)).isFalse();

    plan.rememberSituation(data, germans);
    data.performChange(ChangeFactory.removeUnits(germany, infantry));
    assertThat(plan.isSituationChangedSinceMove(data, germans)).isTrue();
  }

  @Test
  void asksAgainIfTheGameWasLoadedAfterTheMove() {
    goToStep("germanCombatMove");
    plan.setForCombatMove(data, germans, twoOfFirstRule);
    plan.rememberSituation(data, germans);
    goToStep("germanCombatPurchase");

    assertThat(new CombatMovePurchasePlan().isSituationChangedSinceMove(data, germans)).isTrue();
    assertThat(plan.isSituationChangedSinceMove(data, germans)).isFalse();
  }

  @Test
  void anotherMoveBeforeThePurchaseIsNotAChange() {
    final Territory germany = data.getMap().getTerritoryOrThrow("Germany");
    goToStep("germanCombatMove");
    plan.rememberSituation(data, germans);
    goToStep("germanBattle");
    data.performChange(
        ChangeFactory.removeUnits(germany, List.of(germany.getUnits().iterator().next())));
    plan.rememberSituation(data, germans);

    assertThat(plan.isSituationChangedSinceMove(data, germans)).isFalse();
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

    // a client that just loaded the game, maybe with the option turned off
    assertThat(new CombatMovePurchasePlan().hasPlanForPurchaseStep(data, germans)).isTrue();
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

  private void damageAGermanFactory() {
    data.getMap().getTerritoryOrThrow("Germany").getUnitCollection().stream()
        .filter(Matches.unitCanProduceUnits())
        .findFirst()
        .orElseThrow()
        .setUnitDamage(5);
  }

  @Test
  void afterLoadingInTheMergedPhaseRepairsAreOfferedWithThePlannedUnits() {
    damageAGermanFactory();
    goToStep("germanCombatMove");
    plan.setForCombatMove(data, germans, twoOfFirstRule);
    plan.rememberTab(false);
    goToStep("germanCombatPurchase");

    // this client offered repairs in the purchase window; one that just loaded the game did not
    assertThat(plan.offersRepairsAtPurchaseStep(data, germans)).isFalse();
    assertThat(new CombatMovePurchasePlan().offersRepairsAtPurchaseStep(data, germans)).isTrue();
  }

  @Test
  void repairsAreNotOfferedWithThePlannedUnitsWhenNothingIsDamaged() {
    goToStep("germanCombatMove");
    plan.setForCombatMove(data, germans, twoOfFirstRule);
    goToStep("germanCombatPurchase");

    assertThat(new CombatMovePurchasePlan().offersRepairsAtPurchaseStep(data, germans)).isFalse();
  }

  @Test
  void withoutPlannedUnitsTheUsualRepairWindowIsLeftAlone() {
    damageAGermanFactory();
    goToStep("germanCombatPurchase");

    assertThat(new CombatMovePurchasePlan().offersRepairsAtPurchaseStep(data, germans)).isFalse();
  }

  @Test
  void repairsAreOfferedWithThePlannedUnitsOnlyInThePurchaseStepAfterCombatMove() {
    damageAGermanFactory();
    goToStep("germanCombatMove");
    plan.setForCombatMove(data, germans, twoOfFirstRule);

    assertThat(new CombatMovePurchasePlan().offersRepairsAtPurchaseStep(data, germans)).isFalse();
  }

  @Test
  void aSaveLoadedInThePurchaseStepAfterCombatMoveOffersRepairsWithThePlannedUnits()
      throws Exception {
    damageAGermanFactory();
    goToStep("germanCombatMove");
    plan.setForCombatMove(data, germans, twoOfFirstRule);
    plan.rememberTab(false);
    goToStep("germanCombatPurchase");

    final byte[] save = IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, data));
    final GameData loaded = GameDataManager.loadGame(new ByteArrayInputStream(save)).orElseThrow();
    final GamePlayer loadedGermans = loaded.getPlayerList().getPlayerId("Germans");
    final CombatMovePurchasePlan afterLoad = new CombatMovePurchasePlan();

    assertThat(afterLoad.offersRepairsAtPurchaseStep(loaded, loadedGermans)).isTrue();
    assertThat(loadedGermans.getResources().getResourcesCopy())
        .isEqualTo(germans.getResources().getResourcesCopy());
    assertThat(afterLoad.takeForPurchaseStep(loaded, loadedGermans))
        .hasValueSatisfying(
            kept -> assertThat(kept.totalValues()).isEqualTo(twoOfFirstRule.totalValues()));
  }

  private void planEveryPuOnInfantry() {
    germans
        .getResources()
        .putResource(data.getResourceList().getResourceOrThrow(Constants.PUS), 30);
    final IntegerMap<ProductionRule> allPus = new IntegerMap<>();
    allPus.put(data.getProductionRuleList().getProductionRule("buyInfantry"), 10);
    goToStep("germanCombatMove");
    plan.setForCombatMove(data, germans, allPus);
    plan.rememberTab(false);
    goToStep("germanCombatPurchase");
  }

  @Test
  void afterLoadingWithNothingLeftForARepairNoRepairWindowIsShownAndThePlanIsBought() {
    damageAGermanFactory();
    planEveryPuOnInfantry();
    final CombatMovePurchasePlan afterLoad = new CombatMovePurchasePlan();

    assertThat(afterLoad.offersRepairsAtPurchaseStep(data, germans)).isTrue();
    assertThat(afterLoad.planLeavesMoneyForARepair(data, germans)).isFalse();

    afterLoad.skipRepairsAtPurchaseStep(data, germans);

    // the separate repair window is skipped like after the window was opened
    assertThat(afterLoad.wasOpenedThisTurn(data, germans)).isTrue();
    assertThat(afterLoad.offersRepairsAtPurchaseStep(data, germans)).isFalse();
    assertThat(afterLoad.takeForPurchaseStep(data, germans))
        .hasValueSatisfying(kept -> assertThat(kept.totalValues()).isEqualTo(10));
  }

  @Test
  void afterLoadingWithMoneyLeftForOneRepairTheWindowIsShown() {
    damageAGermanFactory();
    planEveryPuOnInfantry();
    final var pus = data.getResourceList().getResourceOrThrow(Constants.PUS);
    germans.getResources().addResource(pus, 1);

    assertThat(new CombatMovePurchasePlan().planLeavesMoneyForARepair(data, germans)).isTrue();
  }

  @Test
  void repairsAreOfferedInTheMapsOwnPurchaseStepAfterCombatMove() {
    final GameSequence sequence = data.getSequence();
    final List<String> names = sequence.getSteps().stream().map(GameStep::getName).toList();
    final GameStep purchase = sequence.getStep(names.indexOf("germanPurchase"));
    sequence.removeStep(names.indexOf("germanCombatPurchase"));
    sequence.insertStepAfter(names.indexOf("germanCombatMove"), purchase);
    sequence.removeStep(names.indexOf("germanPurchase"));
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    damageAGermanFactory();
    goToStep("germanCombatMove");
    plan.setForCombatMove(data, germans, twoOfFirstRule);
    plan.rememberTab(false);
    goToStep("germanPurchase");
    final IntegerMap<Resource> captured = new IntegerMap<>();
    captured.put(data.getResourceList().getResourceOrThrow(Constants.PUS), 30);
    purchaseDelegate().setGainedDuringCombatMove(captured);

    assertThat(plan.offersRepairsAtPurchaseStep(data, germans)).isTrue();
    assertThat(CombatMovePurchasePlan.gainedDuringCombatMove(data).isEmpty()).isTrue();
  }
}
