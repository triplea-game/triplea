package games.strategy.triplea.delegate;

import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.Constants;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.triplea.java.collections.IntegerMap;

final class CombatMoveRepairTest {
  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();
  private final GamePlayer germans = data.getPlayerList().getPlayerId("Germans");
  private final Territory westernGermany = data.getMap().getTerritoryOrThrow("Western Germany");
  private final Territory germany = data.getMap().getTerritoryOrThrow("Germany");
  private final MoveDelegate moveDelegate = (MoveDelegate) data.getDelegate("move");
  private Unit factory;

  @BeforeEach
  void setUp() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    ((PurchaseDelegate) data.getDelegate("purchase")).leavePurchaseForCombatMove(germans);
    factory = firstUnitOfType(germany, "factory_major");
    damage(germany, factory, 6);
    final IDelegateBridge bridge = newDelegateBridge(germans);
    advanceToStep(bridge, "germansCombatMove");
    moveDelegate.setDelegateBridgeAndPlayer(bridge);
    moveDelegate.start();
  }

  private void damage(final Territory territory, final Unit unit, final int amount) {
    final IntegerMap<Unit> damage = new IntegerMap<>();
    damage.put(unit, amount);
    data.performChange(ChangeFactory.bombingUnitDamage(damage, List.of(territory)));
  }

  private Unit firstUnitOfType(final Territory territory, final String type) {
    return territory.getUnitCollection().stream()
        .filter(unit -> unit.getType().getName().equals(type))
        .findFirst()
        .orElseThrow();
  }

  private IntegerMap<RepairRule> repairRule(final String name, final int amount) {
    final RepairRule rule =
        germans.getRepairFrontier().getRules().stream()
            .filter(r -> r.getName().equals(name))
            .findFirst()
            .orElseThrow();
    final IntegerMap<RepairRule> rules = new IntegerMap<>();
    rules.put(rule, amount);
    return rules;
  }

  private @Nullable String setRepairs(final int amount) {
    return moveDelegate.setRepairsDuringCombatMove(
        Map.of(factory, repairRule("repairFactory_Major", amount)));
  }

  private int pus() {
    return germans.getResources().getQuantity(Constants.PUS);
  }

  private void assertRepaired(final int damage, final int pus) {
    assertThat(factory.getUnitDamage()).isEqualTo(damage);
    assertThat(pus()).isEqualTo(pus);
  }

  @Test
  void aRepairIsMadeAndPaidAtOnce() {
    final int pusBefore = pus();

    assertThat(setRepairs(4)).isNull();

    assertRepaired(2, pusBefore - 4);
    assertThat(moveDelegate.getRepairsDuringCombatMove().getRepaired().getInt(factory))
        .isEqualTo(4);
  }

  @Test
  void clearingTheRepairsTakesThemBackAndPaysThemBack() {
    final int pusBefore = pus();
    assertThat(setRepairs(6)).isNull();

    assertThat(moveDelegate.setRepairsDuringCombatMove(Map.of())).isNull();

    assertRepaired(6, pusBefore);
    assertThat(moveDelegate.getRepairsDuringCombatMove()).isNull();
  }

  @Test
  void loweringARepairKeepsTheRest() {
    final int pusBefore = pus();
    assertThat(setRepairs(6)).isNull();

    assertThat(setRepairs(2)).isNull();

    assertRepaired(4, pusBefore - 2);
  }

  @Test
  void repairingBackAndForthAlwaysEndsWhereItShould() {
    final int pusBefore = pus();
    for (final int amount : new int[] {6, 0, 6, 2, 5, 1, 0, 3, 3, 0}) {
      assertThat(setRepairs(amount)).isNull();

      assertRepaired(6 - amount, pusBefore - amount);
    }
  }

  @Test
  void movesAndTheirUndoLeaveTheRepairsAlone() {
    final int pusBefore = pus();
    final Unit fighter = firstUnitOfType(westernGermany, "fighter");
    assertThat(setRepairs(3)).isNull();
    assertThat(
            moveDelegate.performMove(
                new MoveDescription(List.of(fighter), new Route(westernGermany, germany))))
        .isEmpty();

    assertThat(moveDelegate.undoMove(0)).isNull();

    assertRepaired(3, pusBefore - 3);
    assertThat(setRepairs(0)).isNull();
    assertRepaired(6, pusBefore);
  }

  @Test
  void airAndNavalBasesAreLeftToThePurchaseStepBeforeMoving() {
    final Unit airfield = firstUnitOfType(westernGermany, "airfield");
    damage(westernGermany, airfield, 3);
    final int pusBefore = pus();

    assertThat(
            moveDelegate.setRepairsDuringCombatMove(
                Map.of(airfield, repairRule("repairAirfield", 3))))
        .isEqualTo(I18n.text("rules.CombatMoveRepair.baseBeforeMoving", "airfield"));

    assertThat(airfield.getUnitDamage()).isEqualTo(3);
    assertThat(pus()).isEqualTo(pusBefore);
    assertThat(CombatMovePurchase.hasUnitsToRepairDuringCombatMove(data, germans)).isTrue();
    assertThat(setRepairs(6)).isNull();
    assertThat(CombatMovePurchase.hasUnitsToRepairDuringCombatMove(data, germans)).isFalse();
  }

  @Test
  void raisingARepairBeyondWhatThePlayerHasIsRefusedAndChangesNothing() {
    assertThat(setRepairs(1)).isNull();
    data.performChange(
        ChangeFactory.changeResourcesChange(
            germans, data.getResourceList().getResourceOrThrow(Constants.PUS), -pus()));

    assertThat(setRepairs(3)).isEqualTo(I18n.text("rules.PurchaseDelegate.notEnoughResources"));

    assertRepaired(5, 0);
    // paying back the 1 PU is enough for a repair of 1
    assertThat(setRepairs(1)).isNull();
    assertThat(moveDelegate.setRepairsDuringCombatMove(Map.of())).isNull();
    assertThat(pus()).isEqualTo(1);
  }

  @Test
  void repairsAreRefusedOutsideTheMergedTurn() {
    ((PurchaseDelegate) data.getDelegate("purchase")).forgetPurchaseLeftForCombatMove(germans);

    assertThat(setRepairs(3)).isEqualTo(I18n.text("rules.CombatMoveRepair.notInMergedTurn"));
    assertThat(factory.getUnitDamage()).isEqualTo(6);
  }

  @Test
  void negativeRepairsAreRefused() {
    assertThat(setRepairs(-1)).isEqualTo(I18n.text("rules.PurchaseDelegate.negativeQuantity"));
    assertThat(factory.getUnitDamage()).isEqualTo(6);
  }

  @Test
  void repairsMadeAreKeptInSavesAndCanStillBeTakenBack() {
    final int pusBefore = pus();
    assertThat(setRepairs(6)).isNull();

    final MoveDelegate loaded = new MoveDelegate();
    loaded.initialize("move", "Combat Move");
    loaded.loadState(moveDelegate.saveState());
    loaded.setDelegateBridgeAndPlayer(newDelegateBridge(germans));

    assertThat(loaded.getRepairsDuringCombatMove().getRepaired().getInt(factory)).isEqualTo(6);
    assertThat(loaded.setRepairsDuringCombatMove(Map.of())).isNull();
    assertRepaired(6, pusBefore);
  }

  @Test
  void undoingACaptureTakesBackAndPaysBackTheRepairOfTheCapturedFactory() {
    final Territory normandy = data.getMap().getTerritoryOrThrow("Normandy Bordeaux");
    final Unit captured = firstUnitOfType(normandy, "factory_minor");
    damage(normandy, captured, 4);
    emptyOfAllBut(normandy, captured);
    final int pusBefore = pus();
    moveIntoAndCapture(normandy, "Holland Belgium");
    assertThat(captured.getOwner()).isEqualTo(germans);
    final int pusAfterCapture = pus();
    assertThat(
            moveDelegate.setRepairsDuringCombatMove(
                Map.of(
                    captured,
                    repairRule("repairFactory_Minor", 4),
                    factory,
                    repairRule("repairFactory_Major", 2))))
        .isNull();
    assertThat(pus()).isEqualTo(pusAfterCapture - 6);

    assertThat(moveDelegate.undoMove(0)).isNull();

    assertThat(captured.getOwner()).isNotEqualTo(germans);
    assertThat(captured.getUnitDamage()).isEqualTo(4);
    // the repair of the own factory stays
    assertRepaired(4, pusBefore - 2);
  }

  @Test
  void undoingACaptureThatChangedTheFactoryPaysBackItsRepair() {
    final Territory france = data.getMap().getTerritoryOrThrow("France");
    final Unit major = firstUnitOfType(france, "factory_major");
    emptyOfAllBut(france, major);
    final int pusBefore = pus();
    moveIntoAndCapture(france, "Western Germany");
    // a captured major factory becomes a minor one
    final Unit minor = firstUnitOfType(france, "factory_minor");
    damage(france, minor, 3);
    assertThat(
            moveDelegate.setRepairsDuringCombatMove(
                Map.of(minor, repairRule("repairFactory_Minor", 3))))
        .isNull();

    assertThat(moveDelegate.undoMove(0)).isNull();

    assertThat(france.getUnitCollection()).doesNotContain(minor);
    assertThat(pus()).isEqualTo(pusBefore);
    assertThat(moveDelegate.getRepairsDuringCombatMove()).isNull();
  }

  private void emptyOfAllBut(final Territory territory, final Unit kept) {
    data.performChange(
        ChangeFactory.removeUnits(
            territory,
            territory.getUnitCollection().stream().filter(unit -> !unit.equals(kept)).toList()));
  }

  private void moveIntoAndCapture(final Territory territory, final String from) {
    final Territory start = data.getMap().getTerritoryOrThrow(from);
    final Unit armour =
        start.getUnitCollection().stream()
            .filter(unit -> unit.isOwnedBy(germans) && Matches.unitIsLand().test(unit))
            .filter(Matches.unitIsNotInfrastructure())
            .findFirst()
            .orElseThrow();
    assertThat(
            moveDelegate.performMove(
                new MoveDescription(List.of(armour), new Route(start, territory))))
        .isEmpty();
    assertThat(territory.getOwner()).isEqualTo(germans);
  }
}
