package games.strategy.triplea.delegate;

import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameSequence;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameDataUtils;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.Constants;
import games.strategy.triplea.attachments.TriggerAttachment;
import games.strategy.triplea.xml.TestMapGameData;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.triplea.java.collections.IntegerMap;

final class CombatMovePlanTest {
  private final GameData data = TestMapGameData.WW2V3_1941.getGameData();
  private final GamePlayer germans = data.getPlayerList().getPlayerId("Germans");
  private final GamePlayer russians = data.getPlayerList().getPlayerId("Russians");
  private final Resource pus = data.getResourceList().getResourceOrThrow(Constants.PUS);
  private final Territory germany = data.getMap().getTerritoryOrThrow("Germany");
  private final Territory russia = data.getMap().getTerritoryOrThrow("Russia");
  private final MoveDelegate moveDelegate = (MoveDelegate) data.getDelegate("move");
  private final PurchaseDelegate purchaseDelegate = (PurchaseDelegate) data.getDelegate("purchase");
  private final IDelegateBridge bridge = newDelegateBridge(germans);

  private void startCombatMove() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    advanceToStep(bridge, "germanCombatMove");
    moveDelegate.setDelegateBridgeAndPlayer(bridge);
    moveDelegate.start();
  }

  private void startMergedCombatMove() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    advanceToStep(bridge, "germanPurchase");
    purchaseDelegate.leavePurchaseForCombatMove(germans);
    startCombatMove();
  }

  private void startPurchaseStepAfterCombatMove() {
    moveDelegate.end();
    advanceToStep(bridge, "germanCombatPurchase");
    purchaseDelegate.setDelegateBridgeAndPlayer(bridge);
    purchaseDelegate.start();
  }

  private void setPus(final GamePlayer player, final int amount) {
    data.performChange(
        ChangeFactory.changeResourcesChange(
            player, pus, amount - player.getResources().getQuantity(pus)));
  }

  private int pus(final GamePlayer player) {
    return player.getResources().getQuantity(pus);
  }

  private IntegerMap<ProductionRule> buy(final String rule, final int count) {
    final IntegerMap<ProductionRule> purchase = new IntegerMap<>();
    purchase.put(data.getProductionRuleList().getProductionRule(rule), count);
    return purchase;
  }

  private Unit addUnit(final Territory territory, final String type, final GamePlayer owner) {
    final Unit unit = data.getUnitTypeList().getUnitTypeOrThrow(type).create(1, owner).get(0);
    data.performChange(ChangeFactory.addUnits(territory, List.of(unit)));
    return unit;
  }

  private void emptyOut(final Territory territory) {
    data.performChange(
        ChangeFactory.removeUnits(territory, List.copyOf(territory.getUnitCollection())));
  }

  /** A German tank next to an empty Moscow, in a territory the Germans own. */
  private Unit tankNextToEmptyMoscow() {
    emptyOut(russia);
    final Territory next =
        data.getMap().getNeighbors(russia).stream()
            .filter(t -> !t.isWater())
            .findFirst()
            .orElseThrow();
    emptyOut(next);
    data.performChange(ChangeFactory.changeOwner(next, germans));
    return addUnit(next, "armour", germans);
  }

  private Unit damagedFactoryInGermany() {
    final Unit factory =
        germany.getUnitCollection().stream()
            .filter(Matches.unitCanProduceUnits())
            .findFirst()
            .orElseThrow();
    factory.setUnitDamage(2);
    return factory;
  }

  private IntegerMap<RepairRule> oneRepair(final int count) {
    final IntegerMap<RepairRule> repair = new IntegerMap<>();
    repair.put(
        germans.getRepairFrontier().getRules().stream()
            .filter(rule -> rule.getName().equals("repairFactory"))
            .findFirst()
            .orElseThrow(),
        count);
    return repair;
  }

  private Optional<String> move(final Unit unit, final Territory from, final Territory to) {
    return moveDelegate.performMove(new MoveDescription(List.of(unit), new Route(from, to)));
  }

  private Territory nextToMoscow() {
    return data.getMap().getNeighbors(russia).stream()
        .filter(t -> !t.isWater())
        .findFirst()
        .orElseThrow();
  }

  @Nested
  final class CapturedMoney {
    @Test
    void moneyCapturedDuringCombatMoveCannotBeSpentDuringIt() {
      setPus(germans, 20);
      setPus(russians, 30);
      final Unit tank = tankNextToEmptyMoscow();
      startMergedCombatMove();

      assertThat(move(tank, nextToMoscow(), russia)).isEmpty();

      assertThat(pus(germans)).isEqualTo(50);
      assertThat(CombatMovePlan.gainedDuring(germans, moveDelegate.getMovesMade()).getInt(pus))
          .isEqualTo(30);
      // 7 infantry cost 21 of the 20 the Germans had when the move began
      assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyInfantry", 7)))
          .isEqualTo(I18n.text("rules.PurchaseDelegate.notEnoughResources"));
      assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyInfantry", 6))).isNull();
    }

    @Test
    void moneyCapturedDuringCombatMoveCannotBeSpentInThePurchaseStepAfterIt() {
      setPus(germans, 20);
      setPus(russians, 30);
      final Unit tank = tankNextToEmptyMoscow();
      startMergedCombatMove();
      assertThat(move(tank, nextToMoscow(), russia)).isEmpty();
      assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyInfantry", 6))).isNull();

      startPurchaseStepAfterCombatMove();

      assertThat(purchaseDelegate.purchase(buy("buyInfantry", 7)))
          .isEqualTo(I18n.text("rules.PurchaseDelegate.notEnoughResources"));
      assertThat(purchaseDelegate.purchase(buy("buyInfantry", 6))).isNull();
      assertThat(pus(germans)).isEqualTo(32);
    }

    @Test
    void undoingTheCaptureGivesTheMoneyBackAndLeavesNothingCaptured() {
      setPus(germans, 20);
      setPus(russians, 30);
      final Unit tank = tankNextToEmptyMoscow();
      startMergedCombatMove();
      assertThat(move(tank, nextToMoscow(), russia)).isEmpty();

      assertThat(moveDelegate.undoMove(0)).isNull();

      assertThat(pus(germans)).isEqualTo(20);
      assertThat(CombatMovePlan.gainedDuring(germans, moveDelegate.getMovesMade()).isEmpty())
          .isTrue();
    }

    @Test
    void takingAnOrdinaryTerritoryGainsNothingDuringTheMove() {
      setPus(germans, 20);
      final Unit tank = tankNextToEmptyMoscow();
      // Moscow back to the Russians as a plain territory: not a capital for this test
      final Territory target =
          data.getMap().getNeighbors(nextToMoscow()).stream()
              .filter(t -> !t.isWater() && t.isOwnedBy(russians) && !t.equals(russia))
              .findFirst()
              .orElseThrow();
      emptyOut(target);
      startMergedCombatMove();

      assertThat(move(tank, nextToMoscow(), target)).isEmpty();

      assertThat(pus(germans)).isEqualTo(20);
      assertThat(CombatMovePlan.gainedDuring(germans, moveDelegate.getMovesMade()).isEmpty())
          .isTrue();
    }

    @Test
    void moneyLostDuringTheMoveLowersWhatCanBeSpent() {
      setPus(germans, 20);
      startMergedCombatMove();
      // as a neutral charge or fuel would
      setPus(germans, 15);

      assertThat(CombatMovePlan.spendable(germans, new IntegerMap<>()).getInt(pus)).isEqualTo(15);
      assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyInfantry", 6)))
          .isEqualTo(I18n.text("rules.PurchaseDelegate.notEnoughResources"));
    }

    @Test
    void repairsDuringCombatMoveCannotUseCapturedMoney() {
      setPus(germans, 0);
      setPus(russians, 30);
      final Unit tank = tankNextToEmptyMoscow();
      final Unit factory = damagedFactoryInGermany();
      startMergedCombatMove();
      assertThat(move(tank, nextToMoscow(), russia)).isEmpty();

      assertThat(moveDelegate.setRepairsDuringCombatMove(Map.of(factory, oneRepair(1))))
          .isEqualTo(I18n.text("rules.PurchaseDelegate.notEnoughResources"));
    }

    /**
     * Someone took Berlin; on their turn the Germans take Moscow and then free an empty Berlin. The
     * Russian money can't buy anything that turn.
     */
    @Test
    void freeingTheCapitalAfterTakingAnotherCannotSpendTheCapturedMoney() {
      emptyOut(germany);
      data.performChange(ChangeFactory.changeOwner(germany, russians));
      // money from earlier turns, so only the lost capital keeps the purchase step from asking
      setPus(germans, 30);
      setPus(russians, 30);
      final Unit tank = tankNextToEmptyMoscow();
      final Territory nextToGermany =
          data.getMap().getNeighbors(germany).stream()
              .filter(t -> !t.isWater() && t.isOwnedBy(germans))
              .findFirst()
              .orElseThrow();
      final Unit liberator = addUnit(nextToGermany, "armour", germans);
      CombatMovePurchase.addCombatMovePurchaseSteps(data);
      advanceToStep(bridge, "germanPurchase");
      purchaseDelegate.setDelegateBridgeAndPlayer(bridge);
      purchaseDelegate.start();
      // without a capital the purchase step asks nothing, so it can't be left for combat move
      assertThat(purchaseDelegate.delegateCurrentlyRequiresUserInput()).isFalse();
      purchaseDelegate.end();
      startCombatMove();

      assertThat(move(tank, nextToMoscow(), russia)).isEmpty();
      assertThat(move(liberator, nextToGermany, germany)).isEmpty();

      assertThat(germany.isOwnedBy(germans)).isTrue();
      assertThat(pus(germans)).isEqualTo(60);
      assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyInfantry", 1)))
          .isEqualTo(I18n.text("rules.CombatMovePlan.notInMergedTurn"));
      startPurchaseStepAfterCombatMove();
      assertThat(purchaseDelegate.delegateCurrentlyRequiresUserInput()).isFalse();
      assertThat(purchaseDelegate.purchase(buy("buyInfantry", 1)))
          .isEqualTo(I18n.text("rules.PurchaseDelegate.alreadyPurchased"));
    }
  }

  @Nested
  final class PlannedCarriers {
    private Territory seaZoneByGermany() {
      return data.getMap().getNeighbors(germany).stream()
          .filter(Territory::isWater)
          .findFirst()
          .orElseThrow();
    }

    /** A fighter in Germany with one move left, which a move out to sea leaves nowhere to land. */
    private Unit fighterWithOneMoveLeft() {
      final Unit fighter = addUnit(germany, "fighter", germans);
      data.performChange(
          ChangeFactory.unitPropertyChange(
              fighter, BigDecimal.valueOf(3), Unit.PropertyName.ALREADY_MOVED));
      return fighter;
    }

    private void landFightersOnNewCarriers(final boolean allowed) {
      data.getProperties().set(Constants.LHTR_CARRIER_PRODUCTION_RULES, false);
      data.getProperties().set(Constants.LAND_EXISTING_FIGHTERS_ON_NEW_CARRIERS, allowed);
    }

    @Test
    void aPlannedCarrierCountsForLandingLikeABoughtOne() {
      landFightersOnNewCarriers(true);
      setPus(germans, 40);
      final Unit fighter = fighterWithOneMoveLeft();
      startMergedCombatMove();
      assertThat(move(fighter, germany, seaZoneByGermany())).isPresent();

      assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyCarrier", 1))).isNull();

      assertThat(move(fighter, germany, seaZoneByGermany())).isEmpty();
      assertThat(moveDelegate.getMovesMade().get(0).getPlannedCarriersNeeded()).isEqualTo(1);
    }

    @Test
    void theCarrierCannotBeTakenOffThePlanWhileThePlaneNeedsIt() {
      landFightersOnNewCarriers(true);
      setPus(germans, 40);
      final Unit fighter = fighterWithOneMoveLeft();
      startMergedCombatMove();
      assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyCarrier", 1))).isNull();
      assertThat(move(fighter, germany, seaZoneByGermany())).isEmpty();

      assertThat(moveDelegate.setPurchaseDuringCombatMove(new IntegerMap<>()))
          .isEqualTo(I18n.text("rules.CombatMovePlan.carrierNeeded"));
      assertThat(purchaseDelegate.getPendingProductionRules()).isEqualTo(buy("buyCarrier", 1));
      // more carriers, or other units, are fine
      assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyCarrier", 2))).isNull();
      assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyCarrier", 1))).isNull();
    }

    @Test
    void afterUndoingThePlanesMoveTheCarrierCanBeTakenOff() {
      landFightersOnNewCarriers(true);
      setPus(germans, 40);
      final Unit fighter = fighterWithOneMoveLeft();
      startMergedCombatMove();
      assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyCarrier", 1))).isNull();
      assertThat(move(fighter, germany, seaZoneByGermany())).isEmpty();

      assertThat(moveDelegate.undoMove(0)).isNull();

      assertThat(moveDelegate.setPurchaseDuringCombatMove(new IntegerMap<>())).isNull();
    }

    @Test
    void aPlaneThatCanLandAnywayDoesNotLockTheCarrier() {
      landFightersOnNewCarriers(true);
      setPus(germans, 40);
      final Unit fighter = addUnit(germany, "fighter", germans);
      startMergedCombatMove();
      assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyCarrier", 1))).isNull();
      assertThat(move(fighter, germany, seaZoneByGermany())).isEmpty();

      assertThat(moveDelegate.getMovesMade().get(0).getPlannedCarriersNeeded()).isZero();
      assertThat(moveDelegate.setPurchaseDuringCombatMove(new IntegerMap<>())).isNull();
    }

    @Test
    void withoutTheRuleAPlannedCarrierDoesNotCount() {
      landFightersOnNewCarriers(false);
      setPus(germans, 40);
      final Unit fighter = fighterWithOneMoveLeft();
      startMergedCombatMove();
      assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyCarrier", 1))).isNull();

      assertThat(move(fighter, germany, seaZoneByGermany())).isPresent();
    }

    @Test
    void lhtrCarrierRulesCountAPlannedCarrierToo() {
      landFightersOnNewCarriers(false);
      data.getProperties().set(Constants.LHTR_CARRIER_PRODUCTION_RULES, true);
      setPus(germans, 40);
      final Unit fighter = fighterWithOneMoveLeft();
      startMergedCombatMove();
      assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyCarrier", 1))).isNull();

      assertThat(move(fighter, germany, seaZoneByGermany())).isEmpty();
    }

    @Test
    void thePurchaseStepAfterCombatMoveMustBuyTheCarrierAPlaneNeeds() {
      landFightersOnNewCarriers(true);
      setPus(germans, 40);
      final Unit fighter = fighterWithOneMoveLeft();
      startMergedCombatMove();
      assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyCarrier", 1))).isNull();
      assertThat(move(fighter, germany, seaZoneByGermany())).isEmpty();

      startPurchaseStepAfterCombatMove();

      assertThat(purchaseDelegate.purchase(buy("buyInfantry", 1)))
          .isEqualTo(I18n.text("rules.CombatMovePlan.carriersToBuy", 1));
      assertThat(purchaseDelegate.purchase(buy("buyCarrier", 1))).isNull();
    }

    @Test
    void repairsCannotUseTheMoneyForACarrierAPlaneNeeds() {
      landFightersOnNewCarriers(true);
      // a carrier costs 14, so 2 repairs would leave too little
      setPus(germans, 15);
      final Unit factory = damagedFactoryInGermany();
      final Unit fighter = fighterWithOneMoveLeft();
      startMergedCombatMove();
      assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyCarrier", 1))).isNull();
      assertThat(move(fighter, germany, seaZoneByGermany())).isEmpty();

      assertThat(moveDelegate.setRepairsDuringCombatMove(Map.of(factory, oneRepair(2))))
          .isEqualTo(I18n.text("rules.CombatMovePlan.carriersToBuy", 1));
      assertThat(moveDelegate.setRepairsDuringCombatMove(Map.of(factory, oneRepair(1)))).isNull();

      startPurchaseStepAfterCombatMove();
      assertThat(purchaseDelegate.purchase(buy("buyCarrier", 1))).isNull();
    }

    @Test
    void moneySpentAfterTheLockLeavesTooLittleForTheCarrierAndTheTurnCanStillEnd() {
      landFightersOnNewCarriers(true);
      data.getProperties().set(Constants.USE_FUEL_COST, true);
      final IntegerMap<Resource> fuel = new IntegerMap<>();
      fuel.put(pus, 1);
      data.performChange(
          ChangeFactory.attachmentPropertyChange(
              data.getUnitTypeList().getUnitTypeOrThrow("armour").getUnitAttachment(),
              fuel,
              "fuelCost"));
      // a carrier costs 14
      setPus(germans, 14);
      final Unit tank = addUnit(germany, "armour", germans);
      final Unit fighter = fighterWithOneMoveLeft();
      final Territory land =
          data.getMap().getNeighbors(germany).stream()
              .filter(t -> !t.isWater() && t.isOwnedBy(germans))
              .findFirst()
              .orElseThrow();
      startMergedCombatMove();
      assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyCarrier", 1))).isNull();
      assertThat(move(fighter, germany, seaZoneByGermany())).isEmpty();
      assertThat(move(tank, germany, land)).isEmpty();
      assertThat(pus(germans)).isEqualTo(13);

      startPurchaseStepAfterCombatMove();

      assertThat(purchaseDelegate.purchase(new IntegerMap<>())).isNull();
    }

    @Test
    void outsideTheMergedTurnNoPlanCanBeSet() {
      landFightersOnNewCarriers(true);
      startCombatMove();

      assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyCarrier", 1)))
          .isEqualTo(I18n.text("rules.CombatMovePlan.notInMergedTurn"));
      assertThat(CombatMovePlan.plannedCarriers(data, germans)).isEmpty();
    }
  }

  private void startCombatMoveWithThePurchaseRightAfterIt() {
    final GameSequence sequence = data.getSequence();
    final GameStep purchase = step("germanPurchase");
    sequence.removeStep(sequence.getSteps().indexOf(purchase));
    sequence.insertStepAfter(sequence.getSteps().indexOf(step("germanCombatMove")), purchase);
    startCombatMove();
  }

  private GameStep step(final String name) {
    return data.getSequence().getSteps().stream()
        .filter(step -> step.getName().equals(name))
        .findFirst()
        .orElseThrow();
  }

  private void startThePurchaseRightAfterCombatMove() {
    moveDelegate.end();
    advanceToStep(bridge, "germanPurchase");
    purchaseDelegate.setDelegateBridgeAndPlayer(bridge);
    purchaseDelegate.start();
  }

  @Test
  void aPurchaseRightAfterCombatMoveIsPlannedDuringItAndPaidAfterIt() {
    setPus(germans, 10);
    startCombatMoveWithThePurchaseRightAfterIt();

    assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyInfantry", 4))).isNotNull();
    assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyInfantry", 3))).isNull();
    assertThat(pus(germans)).isEqualTo(10);

    startThePurchaseRightAfterCombatMove();
    assertThat(purchaseDelegate.getPendingProductionRules()).isEqualTo(buy("buyInfantry", 3));
    assertThat(purchaseDelegate.purchase(buy("buyInfantry", 3))).isNull();
    assertThat(pus(germans)).isEqualTo(1);
  }

  @Test
  void capturedMoneyCanBeSpentInTheMapsOwnPurchaseStepAfterCombatMove() {
    setPus(germans, 0);
    setPus(russians, 30);
    final Unit tank = tankNextToEmptyMoscow();
    startCombatMoveWithThePurchaseRightAfterIt();
    assertThat(move(tank, nextToMoscow(), russia)).isEmpty();

    assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyInfantry", 1)))
        .isEqualTo(I18n.text("rules.PurchaseDelegate.notEnoughResources"));
    startThePurchaseRightAfterCombatMove();

    assertThat(CombatMovePurchase.canSpendGainsOfCombatMove(data)).isTrue();
    assertThat(purchaseDelegate.purchase(buy("buyInfantry", 10))).isNull();
    purchaseDelegate.end();
    assertThat(CombatMovePurchase.canSpendGainsOfCombatMove(data)).isFalse();
  }

  @Test
  void aCaptureThatWasUndoneLeavesNothingMoreToSpend() {
    setPus(germans, 3);
    setPus(russians, 30);
    final Unit tank = tankNextToEmptyMoscow();
    startCombatMoveWithThePurchaseRightAfterIt();
    assertThat(move(tank, nextToMoscow(), russia)).isEmpty();
    assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyInfantry", 1))).isNull();
    assertThat(moveDelegate.undoMove(0)).isNull();

    startThePurchaseRightAfterCombatMove();

    assertThat(CombatMovePurchase.canSpendGainsOfCombatMove(data)).isFalse();
    assertThat(purchaseDelegate.purchase(buy("buyInfantry", 1))).isNull();
    assertThat(pus(germans)).isZero();
  }

  @Test
  void repairsWaitForThePurchaseRightAfterCombatMove() {
    setPus(germans, 5);
    final Unit factory = damagedFactoryInGermany();
    startCombatMoveWithThePurchaseRightAfterIt();

    assertThat(moveDelegate.setRepairsDuringCombatMove(Map.of(factory, oneRepair(2))))
        .isEqualTo(I18n.text("rules.CombatMoveRepair.notInMergedTurn"));
    startThePurchaseRightAfterCombatMove();

    assertThat(purchaseDelegate.purchaseRepair(Map.of(factory, oneRepair(2)))).isNull();
    assertThat(factory.getUnitDamage()).isZero();
    assertThat(pus(germans)).isEqualTo(3);
  }

  @Test
  void triggersOfThePurchaseRightAfterCombatMoveFireOnce() throws Exception {
    final TriggerAttachment trigger = new TriggerAttachment("triggerTanks", germans, data);
    germans.addAttachment(trigger.getName(), trigger);
    trigger.getPropertyOrThrow("purchase").setValue("1:armour");
    // without conditions a trigger is never met
    trigger.getPropertyOrThrow("invert").setValue("true");
    data.getProperties().set(Constants.USE_TRIGGERS, true);
    final int before = germans.getUnitCollection().size();
    startCombatMoveWithThePurchaseRightAfterIt();

    startThePurchaseRightAfterCombatMove();
    purchaseDelegate.start();
    purchaseDelegate.end();

    assertThat(germans.getUnitCollection().size()).isEqualTo(before + 1);
  }

  @Test
  void aPlaneThatNeedsAPlannedCarrierIsKeptWhenNonCombatMoveEnds() {
    data.getProperties().set(Constants.LAND_EXISTING_FIGHTERS_ON_NEW_CARRIERS, true);
    setPus(germans, 40);
    final Territory sea =
        data.getMap().getNeighbors(germany).stream()
            .filter(Territory::isWater)
            .findFirst()
            .orElseThrow();
    final Unit fighter = addUnit(germany, "fighter", germans);
    data.performChange(
        ChangeFactory.unitPropertyChange(
            fighter, BigDecimal.valueOf(3), Unit.PropertyName.ALREADY_MOVED));
    movePurchaseAfter("germanBattle");
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    advanceToStep(bridge, "germanPurchase");
    purchaseDelegate.leavePurchaseForCombatMove(germans);
    advanceToStep(bridge, "germanNonCombatMove");
    moveDelegate.setDelegateBridgeAndPlayer(bridge);
    moveDelegate.start();
    assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyCarrier", 1))).isNull();
    assertThat(move(fighter, germany, sea)).isEmpty();

    moveDelegate.end();

    assertThat(sea.getUnitCollection()).contains(fighter);
    advanceToStep(bridge, "germanNonCombatPurchase");
    purchaseDelegate.setDelegateBridgeAndPlayer(bridge);
    purchaseDelegate.start();
    assertThat(purchaseDelegate.purchase(buy("buyInfantry", 1)))
        .isEqualTo(I18n.text("rules.CombatMovePlan.carriersToBuy", 1));
    assertThat(purchaseDelegate.purchase(buy("buyCarrier", 1))).isNull();
  }

  @Test
  void planesCannotCountOnACarrierPlannedForThePurchaseRightAfterNonCombatMove() {
    data.getProperties().set(Constants.LAND_EXISTING_FIGHTERS_ON_NEW_CARRIERS, true);
    setPus(germans, 40);
    movePurchaseAfter("germanNonCombatMove");
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    advanceToStep(bridge, "germanNonCombatMove");
    moveDelegate.setDelegateBridgeAndPlayer(bridge);
    moveDelegate.start();

    assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyCarrier", 1))).isNull();

    assertThat(CombatMovePlan.plannedCarriers(data, germans)).isEmpty();
  }

  private void movePurchaseAfter(final String stepName) {
    final var sequence = data.getSequence();
    final var purchase =
        sequence.getSteps().stream()
            .filter(step -> step.getName().equals("germanPurchase"))
            .findFirst()
            .orElseThrow();
    sequence.removeStep(sequence.getSteps().indexOf(purchase));
    sequence.insertStepAfter(
        sequence.getSteps().stream().map(step -> step.getName()).toList().indexOf(stepName),
        purchase);
  }

  @Test
  void withoutACapitalNothingIsPlannedBeforeThePurchaseRightAfterCombatMove() {
    setPus(germans, 30);
    data.performChange(ChangeFactory.changeOwner(germany, russians));
    startCombatMoveWithThePurchaseRightAfterIt();

    assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyInfantry", 1)))
        .isEqualTo(I18n.text("rules.CombatMovePlan.notInMergedTurn"));
    startThePurchaseRightAfterCombatMove();
    assertThat(purchaseDelegate.delegateCurrentlyRequiresUserInput()).isFalse();
  }

  @Test
  void planesCannotCountOnACarrierPlannedForThePurchaseRightAfterCombatMove() {
    data.getProperties().set(Constants.LAND_EXISTING_FIGHTERS_ON_NEW_CARRIERS, true);
    setPus(germans, 40);
    startCombatMoveWithThePurchaseRightAfterIt();

    assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyCarrier", 1))).isNull();

    assertThat(CombatMovePlan.plannedCarriers(data, germans)).isEmpty();
  }

  @Test
  void aSaveMadeDuringCombatMoveKeepsThePlanForThePurchaseRightAfterIt() {
    setPus(germans, 10);
    startCombatMoveWithThePurchaseRightAfterIt();
    assertThat(moveDelegate.setPurchaseDuringCombatMove(buy("buyInfantry", 3))).isNull();

    final GameData loaded =
        GameDataUtils.cloneGameData(data, GameDataManager.Options.forSaveGame()).orElseThrow();

    final GamePlayer loadedGermans = loaded.getPlayerList().getPlayerId("Germans");
    assertThat(CombatMovePurchase.isPurchaseLeftForCombatMove(loaded, loadedGermans)).isTrue();
    assertThat(
            CombatMovePurchase.findPurchaseDelegateForCurrentCombatMove(loaded, loadedGermans)
                .orElseThrow()
                .getPendingProductionRules()
                .totalValues())
        .isEqualTo(3);
  }
}
