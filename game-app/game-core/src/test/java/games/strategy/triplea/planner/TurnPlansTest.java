package games.strategy.triplea.planner;

import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.triplea.Constants;
import games.strategy.triplea.delegate.AbstractDelegateTestCase;
import games.strategy.triplea.delegate.AbstractEndTurnDelegate;
import games.strategy.triplea.delegate.MoveDelegate;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.triplea.java.collections.IntegerMap;

class TurnPlansTest extends AbstractDelegateTestCase {
  @TempDir private Path folder;
  private IDelegateBridge moveBridge;
  private MoveDelegate moveDelegate;
  private TurnPlans plans;

  @BeforeEach
  void startCombatMove() {
    moveBridge = newDelegateBridge(british);
    advanceToStep(moveBridge, "britishCombatMove");
    moveDelegate = (MoveDelegate) gameData.getSequence().getStep().getDelegate();
    moveDelegate.setDelegateBridgeAndPlayer(moveBridge);
    moveDelegate.start();
    plans = newPlans(british);
    plans.updateStep();
  }

  private TurnPlans newPlans(final GamePlayer... localPlayers) {
    return new TurnPlans(gameData, List.of(localPlayers), new TurnPlanFiles(folder));
  }

  private Map<PlannedMove, String> goToStep(final String name) {
    advanceToStep(moveBridge, name);
    return plans.updateStep();
  }

  private List<Unit> pick(final int count, final UnitType type, final Territory from) {
    return from.getUnits().stream()
        .filter(unit -> unit.getType().equals(type) && unit.isOwnedBy(british))
        .limit(count)
        .toList();
  }

  private static Set<UUID> idsOf(final List<Unit> units) {
    return units.stream().map(Unit::getId).collect(Collectors.toSet());
  }

  private static List<String> namesOf(final Territory... territories) {
    return Stream.of(territories).map(Territory::getName).toList();
  }

  private List<List<String>> routesLeft() {
    return plans.getTripsLeft().stream().map(trip -> trip.move().route()).toList();
  }

  private Map<PlannedMove, String> makeAllMoves() {
    final Map<PlannedMove, String> refusals =
        new TurnPlanMover(gameData, moveDelegate).makeAllMoves(plans.getPlan(british));
    plans.setMovesMade(moveDelegate.getMovesMade());
    return refusals;
  }

  @Test
  void aPlannedMoveIsStillThereAfterARestart() {
    plans.addMove(Set.of(), pick(1, armour, egypt), new Route(egypt, eastAfrica));

    final TurnPlans restarted = newPlans(british);

    assertThat(restarted.getPlan(british)).isEqualTo(plans.getPlan(british));
    assertThat(restarted.getPlan(british).isEmpty()).isFalse();
  }

  @Test
  void aPlanWithUnitsThatThisSaveDoesNotHaveYetLeavesSeaTripsPossible() {
    final TurnPlan planOfLaterSave =
        TurnPlan.EMPTY.withMove(Set.of(UUID.randomUUID()), namesOf(egypt, eastAfrica));
    new TurnPlanFiles(folder)
        .save(gameData.getUnits().getUnits(), Map.of(british.getName(), planOfLaterSave));
    plans = newPlans(british);
    plans.updateStep();

    plans.addMove(Set.of(), pick(1, armour, egypt), new Route(egypt, redSea, mozambiqueSeaZone));

    assertThat(routesLeft()).isNotEmpty();
  }

  @Test
  void oneRouteOverSeaTakesTroopsToTheOtherCoastThisTurn() {
    final List<Unit> tank = pick(1, armour, egypt);
    plans.addMove(Set.of(), tank, new Route(egypt, redSea, mozambiqueSeaZone, kenya));

    assertThat(makeAllMoves()).isEmpty();

    assertThat(kenya.getUnits()).containsAll(tank);
    assertThat(plans.getTripsLeft()).isEmpty();
  }

  @Test
  void troopsPlannedLaterGetATransportOfTheirOwn() {
    final List<Unit> tank = pick(1, armour, egypt);
    final List<Unit> infantryman = pick(1, infantry, eastAfrica);
    plans.addMove(Set.of(), tank, new Route(egypt, redSea, mozambiqueSeaZone));
    plans.addMove(Set.of(), infantryman, new Route(eastAfrica, redSea, mozambiqueSeaZone));

    final List<Set<UUID>> transports =
        plans.getPlan(british).moves().stream()
            .filter(move -> move.route().equals(namesOf(redSea, mozambiqueSeaZone)))
            .map(PlannedMove::units)
            .map(
                units ->
                    units.stream()
                        .filter(id -> gameData.getUnits().get(id).getType().equals(transport))
                        .collect(Collectors.toSet()))
            .toList();
    assertThat(transports).hasSize(2).doesNotHaveDuplicates().allMatch(ids -> ids.size() == 1);
  }

  @Test
  void finishingThePhaseLeavesTheRestOfALongMove() {
    plans.addMove(
        Set.of(), pick(1, armour, egypt), new Route(egypt, eastAfrica, kenya, southAfrica));
    makeAllMoves();

    goToStep("britishBattle");

    assertThat(plans.getPlan(british).moves())
        .extracting(PlannedMove::route)
        .containsExactly(namesOf(kenya, southAfrica));
  }

  @Test
  void refusedMovesAreRemovedWithWhatFollowsThemAndUntriedOnesStay() {
    final List<Unit> infantrymen = pick(2, infantry, eastAfrica);
    plans.addMove(Set.of(), infantrymen, new Route(eastAfrica, southAfrica));
    final PlannedMove refused = plans.getPlan(british).moves().getFirst();
    plans.addMove(Set.of(refused.id()), infantrymen, new Route(southAfrica, kenya));
    plans.addRefusals(makeAllMoves());
    assertThat(plans.getRefusal(refused)).isPresent();
    plans.addMove(Set.of(), pick(1, armour, egypt), new Route(egypt, eastAfrica));
    gameData.performChange(ChangeFactory.removeUnits(eastAfrica, infantrymen.subList(0, 1)));

    assertThat(goToStep("britishNonCombatMove")).isEmpty();
    assertThat(goToStep("britishPlace").keySet())
        .extracting(PlannedMove::units)
        .containsExactly(idsOf(infantrymen.subList(1, 2)));
    assertThat(routesLeft()).containsExactly(namesOf(egypt, eastAfrica));
  }

  @Test
  void aRefusedMoveThatWasMadeAfterAllIsNotRemoved() {
    plans.addMove(Set.of(), pick(1, armour, egypt), new Route(egypt, eastAfrica));
    plans.addRefusals(Map.of(plans.getPlan(british).moves().getFirst(), "Not in combat move"));
    makeAllMoves();

    goToStep("britishBattle");

    assertThat(goToStep("britishPlace")).isEmpty();
  }

  @Test
  void cargoSailsWithItsTransportUnlessItGetsOffFirst() {
    final List<Unit> tank = pick(1, armour, egypt);
    plans.addMove(Set.of(), tank, new Route(egypt, redSea));
    makeAllMoves();
    goToStep("britishNonCombatMove");
    final List<Unit> loaded = List.of(tank.getFirst().getTransportedBy());

    plans.addMove(Set.of(), loaded, new Route(redSea, mozambiqueSeaZone));
    assertThat(plans.getPlan(british).moves().getLast().units()).containsAll(idsOf(tank));

    plans.addMove(Set.of(), tank, new Route(redSea, eastAfrica));
    plans.addMove(Set.of(), loaded, new Route(redSea, mozambiqueSeaZone));
    assertThat(plans.getPlan(british).moves().getLast().units()).isEqualTo(idsOf(loaded));
  }

  @Test
  void troopsAtSeaLandWhereTheyAreGoingAndDoNotWalkThere() {
    final List<Unit> tank = pick(1, armour, egypt);

    assertThat(plans.findRoute(redSea, kenya, tank))
        .contains(new Route(redSea, mozambiqueSeaZone, kenya));
  }

  @Test
  void enemiesWhoShareTheScreenDoNotSeeEachOthersPlans() {
    final GamePlayer americans = gameData.getPlayerList().getPlayerId("Americans");
    final TurnPlans shared = newPlans(british, germans, americans);

    assertThat(shared.getPlanningPlayers()).containsExactly(british, americans);

    advanceToStep(moveBridge, "japaneseCombatMove");
    assertThat(shared.getPlanningPlayers()).containsExactly(british, germans, americans);
  }

  @Test
  void everybodyPlansInAStepThatBelongsToNoPlayer() {
    advanceToStep(moveBridge, "gameInitDelegate");

    assertThat(plans.getPlanningPlayers()).containsExactly(british);
  }

  @Test
  void aTripIsReadyOnceItsUnitsAreAtTheStart() {
    final List<Unit> tank = pick(1, armour, egypt);
    plans.addMove(Set.of(), tank, new Route(egypt, eastAfrica));
    plans.addMove(
        Set.of(plans.getPlan(british).moves().getFirst().id()), tank, new Route(eastAfrica, kenya));

    assertThat(plans.getTripsLeft()).extracting(plans::canStart).containsExactly(true, false);
  }

  private List<Unit> addInfantryman(final Territory territory) {
    final List<Unit> infantryman = infantry.create(1, british);
    gameData.performChange(ChangeFactory.addUnits(territory, infantryman));
    return infantryman;
  }

  @Test
  void troopsWaitForATransportThatArrivesInALaterTurn() {
    final List<Unit> infantryman = addInfantryman(southAfrica);
    plans.addMove(
        Set.of(),
        pick(1, transport, redSea),
        new Route(redSea, mozambiqueSeaZone, southAfricaSeaZone, angolaSeaZone));
    plans.addMove(Set.of(), infantryman, new Route(southAfrica, angolaSeaZone, congoSeaZone));

    assertThat(plans.getTripsLeft())
        .extracting(plans::canStart)
        .containsExactly(true, false, false);
    assertThat(makeAllMoves()).isEmpty();

    assertThat(southAfrica.getUnits()).containsAll(infantryman);
    assertThat(goToStep("britishPlace")).isEmpty();
    assertThat(routesLeft())
        .containsExactly(
            namesOf(southAfricaSeaZone, angolaSeaZone),
            namesOf(southAfrica, angolaSeaZone),
            namesOf(angolaSeaZone, congoSeaZone));
  }

  @Test
  void troopsPlannedBeforeTheirTransportLoadAfterItArrives() {
    final List<Unit> infantryman = addInfantryman(kenya);
    plans.addMove(Set.of(), infantryman, new Route(kenya, mozambiqueSeaZone));
    final UUID loading = plans.getPlan(british).moves().getFirst().id();
    plans.addMove(Set.of(), pick(1, transport, redSea), new Route(redSea, mozambiqueSeaZone));
    plans.addMove(Set.of(loading), infantryman, new Route(mozambiqueSeaZone, redSea));

    assertThat(plans.getTripsLeft())
        .extracting(plans::canStart)
        .containsExactly(false, true, false);
    assertThat(makeAllMoves()).isEmpty();

    assertThat(redSea.getUnits()).containsAll(infantryman);
  }

  @Test
  void troopsThatJoinOthersOnBoardGetATransportToo() {
    final List<Unit> tanks = pick(2, armour, egypt);
    plans.addMove(Set.of(), tanks.subList(0, 1), new Route(egypt, redSea));
    makeAllMoves();
    goToStep("britishNonCombatMove");
    plans.addMove(Set.of(), tanks.subList(1, 2), new Route(egypt, redSea));
    final UUID loading = plans.getPlan(british).moves().getLast().id();

    plans.addMove(Set.of(loading), tanks, new Route(redSea, mozambiqueSeaZone));

    assertThat(plans.getPlan(british).moves().getLast().units())
        .containsAll(idsOf(tanks))
        .contains(tanks.getFirst().getTransportedBy().getId())
        .hasSize(4);
  }

  private IntegerMap<ProductionRule> purchaseOf(final String rule, final int count) {
    return new IntegerMap<>(
        Map.of(gameData.getProductionRuleList().getProductionRule(rule), count));
  }

  private void setPus(final int count) {
    final Resource pus = gameData.getResourceList().getResourceOrThrow(Constants.PUS);
    final int change = count - british.getResources().getQuantity(pus);
    gameData.performChange(ChangeFactory.changeResourcesChange(british, pus, change));
  }

  @Test
  void aPlannedPurchaseIsStillThereInThePurchasePhaseAndGoneAfterIt() {
    plans.setPurchase(british, purchaseOf("buyInfantry", 2));
    goToStep("japanesePurchase");
    goToStep("japaneseCombatMove");
    goToStep("britishPurchase");

    final TurnPlans restarted = newPlans(british);
    restarted.updateStep();
    assertThat(restarted.getPurchase(british).rules()).isEqualTo(purchaseOf("buyInfantry", 2));

    advanceToStep(moveBridge, "britishCombatMove");
    restarted.updateStep();
    assertThat(restarted.getPurchase(british).rules().isEmpty()).isTrue();
    assertThat(folder).isEmptyDirectory();
  }

  @Test
  void aPlannedPurchaseIsGoneWhenThePurchasePhaseWasSkipped() {
    goToStep("russianEndTurn");
    plans.setPurchase(british, purchaseOf("buyInfantry", 2));

    goToStep("britishBattle");

    assertThat(plans.getPlan(british).isEmpty()).isTrue();
  }

  @Test
  void movesOutliveThePurchasePhaseAndPurchasesOutliveAMovePhase() {
    plans.setPurchase(british, purchaseOf("buyInfantry", 2));
    plans.addMove(Set.of(), pick(1, armour, egypt), new Route(egypt, eastAfrica, kenya));

    goToStep("britishEndTurn");
    assertThat(plans.getPurchase(british).rules()).isEqualTo(purchaseOf("buyInfantry", 2));
    goToStep("britishCombatMove");

    assertThat(plans.getPlan(british).purchase()).isEmpty();
    assertThat(routesLeft()).containsExactly(namesOf(egypt, eastAfrica, kenya));
  }

  @Test
  void playersDoNotPlanAPurchaseWhileTheyBuy() {
    final GamePlayer americans = gameData.getPlayerList().getPlayerId("Americans");
    final TurnPlans shared = newPlans(british, americans);

    assertThat(shared.getPurchasePlanners()).containsExactly(british, americans);

    advanceToStep(moveBridge, "britishPurchase");
    assertThat(shared.getPurchasePlanners()).containsExactly(americans);
  }

  @Test
  void theBudgetHasTheIncomeUpToTheNextPurchase() {
    final Resource pus = gameData.getResourceList().getResourceOrThrow(Constants.PUS);
    final int income = AbstractEndTurnDelegate.findEstimatedIncome(british, gameData).getInt(pus);
    assertThat(income).isPositive();
    setPus(4);

    assertThat(plans.getBudget(british).getQuantity(pus)).isEqualTo(4 + income);

    goToStep("britishEndTurn");
    assertThat(plans.getBudget(british).getQuantity(pus)).isEqualTo(4);
    goToStep("japaneseCombatMove");
    assertThat(plans.getBudget(british).getQuantity(pus)).isEqualTo(4);
    goToStep("britishPurchase");
    assertThat(plans.getBudget(british).getQuantity(pus)).isEqualTo(4);
  }

  @Test
  void whatThePlayerCannotAffordAnyMoreIsLeftOut() {
    goToStep("japaneseCombatMove");
    plans.setPurchase(british, purchaseOf("buyInfantry", 3));
    setPus(7);

    final PlannedPurchase purchase = plans.getPurchase(british);

    assertThat(purchase.rules()).isEqualTo(purchaseOf("buyInfantry", 2));
    assertThat(purchase.leftOut()).isEqualTo(new IntegerMap<>(Map.of(infantry, 1)));
  }

  @Test
  void whatWasLeftOutStaysInThePlanUnlessThePlayerChangesThePurchase() {
    goToStep("japaneseCombatMove");
    plans.setPurchase(british, purchaseOf("buyInfantry", 3));
    setPus(7);
    final IntegerMap<ProductionRule> shown = plans.getPurchase(british).rules();

    plans.changePurchase(british, shown, purchaseOf("buyInfantry", 2));
    setPus(9);
    assertThat(plans.getPurchase(british).rules()).isEqualTo(purchaseOf("buyInfantry", 3));

    plans.changePurchase(british, shown, purchaseOf("buyInfantry", 1));
    assertThat(plans.getPurchase(british).rules()).isEqualTo(purchaseOf("buyInfantry", 1));
  }

  @Test
  void aPurchaseOfWhichNothingIsAffordableIsShownAsNoPurchase() {
    goToStep("japaneseCombatMove");
    plans.setPurchase(british, purchaseOf("buyInfantry", 3));
    setPus(0);

    plans.changePurchase(british, plans.getPurchase(british).rules(), new IntegerMap<>());

    assertThat(plans.getPlan(british).purchase()).isEqualTo(Map.of("buyInfantry", 3));
  }
}
