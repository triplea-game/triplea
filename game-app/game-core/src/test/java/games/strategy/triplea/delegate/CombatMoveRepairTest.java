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
import java.math.BigDecimal;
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
  private Unit airfield;
  private Unit fighter;

  @BeforeEach
  void setUp() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    ((PurchaseDelegate) data.getDelegate("purchase")).leavePurchaseForCombatMove(germans);
    airfield = firstUnitOfType(westernGermany, "airfield");
    fighter = firstUnitOfType(westernGermany, "fighter");
    // disabled: more damage than maxOperationalDamage
    final IntegerMap<Unit> damage = new IntegerMap<>();
    damage.put(airfield, 3);
    data.performChange(ChangeFactory.bombingUnitDamage(damage, List.of(westernGermany)));
    final IDelegateBridge bridge = newDelegateBridge(germans);
    advanceToStep(bridge, "germansCombatMove");
    moveDelegate.setDelegateBridgeAndPlayer(bridge);
    moveDelegate.start();
  }

  private Unit firstUnitOfType(final Territory territory, final String type) {
    return territory.getUnitCollection().stream()
        .filter(unit -> unit.getType().getName().equals(type) && unit.isOwnedBy(germans))
        .findFirst()
        .orElseThrow();
  }

  private Map<Unit, IntegerMap<RepairRule>> airfieldRepair(final int amount) {
    return Map.of(airfield, repairRule("repairAirfield", amount));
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
    return moveDelegate.setRepairsDuringCombatMove(airfieldRepair(amount));
  }

  private int pus() {
    return germans.getResources().getQuantity(Constants.PUS);
  }

  private void setMoved(final Unit unit, final int moved) {
    data.performChange(
        ChangeFactory.unitPropertyChange(
            unit, BigDecimal.valueOf(moved), Unit.PropertyName.ALREADY_MOVED));
  }

  private void assertRepaired(final int damage, final int pus, final int fighterBonus) {
    assertThat(airfield.getUnitDamage()).isEqualTo(damage);
    assertThat(pus()).isEqualTo(pus);
    assertThat(fighter.getBonusMovement()).isEqualTo(fighterBonus);
  }

  @Test
  void repairGivesTheBonusAtOnceToAPlaneThatAlreadyMoved() {
    assertThat(fighter.getBonusMovement()).isZero();
    assertThat(
            moveDelegate.performMove(
                new MoveDescription(List.of(fighter), new Route(westernGermany, germany))))
        .isEmpty();
    final int pusBefore = pus();

    assertThat(setRepairs(3)).isNull();

    assertRepaired(0, pusBefore - 3, 1);
    assertThat(fighter.getMovementLeft()).isEqualByComparingTo(BigDecimal.valueOf(4));
  }

  @Test
  void unitsThatDidNotStartAtTheBaseGetNoBonus() {
    final Unit other = firstUnitOfType(germany, "tactical_bomber");
    assertThat(
            moveDelegate.performMove(
                new MoveDescription(List.of(other), new Route(germany, westernGermany))))
        .isEmpty();

    assertThat(setRepairs(3)).isNull();

    assertThat(other.getBonusMovement()).isZero();
  }

  @Test
  void clearingTheRepairsTakesThemBackAndPaysThemBack() {
    final int pusBefore = pus();
    assertThat(setRepairs(3)).isNull();

    assertThat(moveDelegate.setRepairsDuringCombatMove(Map.of())).isNull();

    assertRepaired(3, pusBefore, 0);
    assertThat(moveDelegate.getRepairsDuringCombatMove()).isNull();
  }

  @Test
  void loweringARepairKeepsTheRest() {
    final int pusBefore = pus();
    assertThat(setRepairs(3)).isNull();

    assertThat(setRepairs(1)).isNull();

    // still operational with 2 damage
    assertRepaired(2, pusBefore - 1, 1);
    assertThat(moveDelegate.getRepairsDuringCombatMove().getRepaired().getInt(airfield))
        .isEqualTo(1);
  }

  @Test
  void loweringIsRefusedWhileAPlaneUsesTheBonusAndChangesNothing() {
    final int pusBefore = pus();
    assertThat(setRepairs(3)).isNull();
    setMoved(fighter, 5);

    assertThat(setRepairs(0)).contains("fighter").contains("undo that move first");

    assertRepaired(0, pusBefore - 3, 1);
    assertThat(moveDelegate.getRepairsDuringCombatMove()).isNotNull();
    // a repair that keeps the base working is fine
    assertThat(setRepairs(1)).isNull();
    assertRepaired(2, pusBefore - 1, 1);

    setMoved(fighter, 4);
    assertThat(setRepairs(0)).isNull();
    assertRepaired(3, pusBefore, 0);
  }

  @Test
  void aPlaneThatMovedLessThanItCouldWithoutTheBonusDoesNotBlockLowering() {
    assertThat(
            moveDelegate.performMove(
                new MoveDescription(List.of(fighter), new Route(westernGermany, germany))))
        .isEmpty();
    assertThat(setRepairs(3)).isNull();

    assertThat(setRepairs(0)).isNull();

    assertThat(fighter.getMovementLeft()).isEqualByComparingTo(BigDecimal.valueOf(3));
  }

  @Test
  void aUnitOutOfMovementBeforeTheRepairGetsNoBonusAndDoesNotBlockLowering() {
    data.performChange(ChangeFactory.markNoMovementChange(fighter));
    assertThat(setRepairs(3)).isNull();

    assertThat(fighter.getBonusMovement()).isZero();
    assertThat(fighter.getMovementLeft()).isNotPositive();
    assertThat(setRepairs(0)).isNull();
    assertThat(fighter.getMovementLeft()).isNotPositive();
  }

  @Test
  void aUnitMarkedOutOfMovementAfterTheRepairDoesNotBlockLowering() {
    assertThat(setRepairs(3)).isNull();
    data.performChange(ChangeFactory.markNoMovementChange(fighter));

    assertThat(setRepairs(0)).isNull();

    assertThat(fighter.getMovementLeft()).isNotPositive();
    assertThat(setRepairs(3)).isNull();
    assertThat(fighter.getMovementLeft()).isNotPositive();
  }

  @Test
  void repairingBackAndForthAlwaysEndsWhereItShould() {
    final int pusBefore = pus();
    for (final int amount : new int[] {3, 0, 3, 2, 3, 1, 0, 2, 2, 0}) {
      assertThat(setRepairs(amount)).isNull();

      assertRepaired(3 - amount, pusBefore - amount, amount == 0 ? 0 : 1);
    }
    assertThat(fighter.getAlreadyMoved()).isEqualByComparingTo(BigDecimal.ZERO);
  }

  @Test
  void movesCanBeUndoneAndRedoneAroundRepairs() {
    final Route toGermany = new Route(westernGermany, germany);
    assertThat(moveDelegate.performMove(new MoveDescription(List.of(fighter), toGermany)))
        .isEmpty();
    assertThat(setRepairs(3)).isNull();
    assertThat(moveDelegate.undoMove(0)).isNull();
    assertThat(fighter.getMovementLeft()).isEqualByComparingTo(BigDecimal.valueOf(5));

    assertThat(setRepairs(0)).isNull();
    assertThat(fighter.getMovementLeft()).isEqualByComparingTo(BigDecimal.valueOf(4));
    assertThat(moveDelegate.performMove(new MoveDescription(List.of(fighter), toGermany)))
        .isEmpty();
    assertThat(setRepairs(3)).isNull();
    assertThat(fighter.getMovementLeft()).isEqualByComparingTo(BigDecimal.valueOf(4));
  }

  @Test
  void raisingARepairBeyondWhatThePlayerHasIsRefusedAndChangesNothing() {
    assertThat(setRepairs(1)).isNull();
    data.performChange(
        ChangeFactory.changeResourcesChange(
            germans, data.getResourceList().getResourceOrThrow(Constants.PUS), -pus()));

    assertThat(setRepairs(3)).isEqualTo(I18n.text("rules.PurchaseDelegate.notEnoughResources"));

    assertRepaired(2, 0, 1);
    // paying back the 1 PU is enough for a repair of 1
    assertThat(setRepairs(1)).isNull();
    assertThat(moveDelegate.setRepairsDuringCombatMove(Map.of())).isNull();
    assertThat(pus()).isEqualTo(1);
  }

  @Test
  void repairsAreRefusedOutsideTheMergedTurn() {
    ((PurchaseDelegate) data.getDelegate("purchase")).forgetPurchaseLeftForCombatMove(germans);

    assertThat(setRepairs(3)).isEqualTo(I18n.text("rules.CombatMoveRepair.notInMergedTurn"));
    assertThat(airfield.getUnitDamage()).isEqualTo(3);
  }

  @Test
  void negativeRepairsAreRefused() {
    assertThat(setRepairs(-1)).isEqualTo(I18n.text("rules.PurchaseDelegate.negativeQuantity"));
    assertThat(airfield.getUnitDamage()).isEqualTo(3);
  }

  @Test
  void repairsMadeAreKeptInSavesAndCanStillBeTakenBack() {
    final int pusBefore = pus();
    assertThat(setRepairs(3)).isNull();

    final MoveDelegate loaded = new MoveDelegate();
    loaded.initialize("move", "Combat Move");
    loaded.loadState(moveDelegate.saveState());
    loaded.setDelegateBridgeAndPlayer(newDelegateBridge(germans));

    assertThat(loaded.getRepairsDuringCombatMove().getRepaired().getInt(airfield)).isEqualTo(3);
    assertThat(loaded.setRepairsDuringCombatMove(Map.of())).isNull();
    assertRepaired(3, pusBefore, 0);
  }

  @Test
  void undoingTheMoveOfAUnitLeftOutOfTheBonusGivesItTheBonus() {
    assertThat(
            moveDelegate.performMove(
                new MoveDescription(List.of(fighter), new Route(westernGermany, germany))))
        .isEmpty();
    data.performChange(ChangeFactory.markNoMovementChange(fighter));
    assertThat(setRepairs(3)).isNull();
    assertThat(fighter.getBonusMovement()).isZero();

    assertThat(moveDelegate.undoMove(0)).isNull();

    assertThat(fighter.getBonusMovement()).isEqualTo(1);
    assertThat(fighter.getMovementLeft()).isEqualByComparingTo(BigDecimal.valueOf(5));
    assertThat(moveDelegate.getRepairsDuringCombatMove().getRepaired().getInt(airfield))
        .isEqualTo(3);
  }

  @Test
  void withTwoBasesRepairedOnlyTheOneAPlaneNeedsIsKept() {
    final Unit harbour = firstUnitOfType(westernGermany, "harbour");
    final IntegerMap<Unit> damage = new IntegerMap<>();
    damage.put(harbour, 3);
    data.performChange(ChangeFactory.bombingUnitDamage(damage, List.of(westernGermany)));
    final int pusBefore = pus();
    final IntegerMap<RepairRule> harbourRepair = repairRule("repairHarbour", 3);
    assertThat(
            moveDelegate.setRepairsDuringCombatMove(
                Map.of(airfield, airfieldRepair(3).get(airfield), harbour, harbourRepair)))
        .isNull();
    setMoved(fighter, 5);

    assertThat(moveDelegate.setRepairsDuringCombatMove(Map.of(harbour, harbourRepair)))
        .contains("fighter");
    assertThat(moveDelegate.setRepairsDuringCombatMove(airfieldRepair(3))).isNull();

    assertThat(harbour.getUnitDamage()).isEqualTo(3);
    assertRepaired(0, pusBefore - 3, 1);
  }
}
