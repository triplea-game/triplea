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

  private Map<Unit, IntegerMap<RepairRule>> fullAirfieldRepair() {
    final RepairRule rule =
        germans.getRepairFrontier().getRules().stream()
            .filter(r -> r.getName().equals("repairAirfield"))
            .findFirst()
            .orElseThrow();
    final IntegerMap<RepairRule> rules = new IntegerMap<>();
    rules.put(rule, 3);
    return Map.of(airfield, rules);
  }

  private int pus() {
    return germans.getResources().getQuantity(Constants.PUS);
  }

  @Test
  void repairGivesTheBonusAtOnceToAPlaneThatAlreadyMoved() {
    assertThat(fighter.getBonusMovement()).isZero();
    assertThat(
            moveDelegate.performMove(
                new MoveDescription(List.of(fighter), new Route(westernGermany, germany))))
        .isEmpty();
    final int pusBefore = pus();

    assertThat(moveDelegate.repairDuringCombatMove(fullAirfieldRepair())).isNull();

    assertThat(airfield.getUnitDamage()).isZero();
    assertThat(pus()).isLessThan(pusBefore);
    assertThat(fighter.getBonusMovement()).isEqualTo(1);
    assertThat(fighter.getMovementLeft()).isEqualByComparingTo(BigDecimal.valueOf(4));
  }

  @Test
  void unitsThatDidNotStartAtTheBaseGetNoBonus() {
    final Unit other = firstUnitOfType(germany, "tactical_bomber");
    assertThat(
            moveDelegate.performMove(
                new MoveDescription(List.of(other), new Route(germany, westernGermany))))
        .isEmpty();

    assertThat(moveDelegate.repairDuringCombatMove(fullAirfieldRepair())).isNull();

    assertThat(other.getBonusMovement()).isZero();
  }

  @Test
  void repairCanBeUndoneUntilAUnitUsesItsBonus() {
    final int pusBefore = pus();
    assertThat(moveDelegate.repairDuringCombatMove(fullAirfieldRepair())).isNull();
    data.performChange(ChangeFactory.markNoMovementChange(fighter));

    assertThat(moveDelegate.undoLastRepairDuringCombatMove()).contains("undo that move first");

    data.performChange(
        ChangeFactory.unitPropertyChange(
            fighter, BigDecimal.valueOf(4), Unit.PropertyName.ALREADY_MOVED));
    assertThat(moveDelegate.undoLastRepairDuringCombatMove()).isNull();

    assertThat(pus()).isEqualTo(pusBefore);
    assertThat(airfield.getUnitDamage()).isEqualTo(3);
    assertThat(fighter.getBonusMovement()).isZero();
    assertThat(moveDelegate.getRepairsMadeDuringCombatMove()).isEmpty();
    assertThat(moveDelegate.undoLastRepairDuringCombatMove())
        .isEqualTo(I18n.text("rules.CombatMoveRepair.nothingToUndo"));
  }

  @Test
  void aUnitOutOfMovementBeforeTheRepairDoesNotBlockItsUndo() {
    data.performChange(ChangeFactory.markNoMovementChange(fighter));
    assertThat(moveDelegate.repairDuringCombatMove(fullAirfieldRepair())).isNull();

    assertThat(moveDelegate.undoLastRepairDuringCombatMove()).isNull();
  }

  @Test
  void repairsAreRefusedOutsideTheMergedTurn() {
    ((PurchaseDelegate) data.getDelegate("purchase")).forgetPurchaseLeftForCombatMove(germans);

    assertThat(moveDelegate.repairDuringCombatMove(fullAirfieldRepair()))
        .isEqualTo(I18n.text("rules.CombatMoveRepair.notInMergedTurn"));
    assertThat(airfield.getUnitDamage()).isEqualTo(3);
  }

  @Test
  void repairsAreRefusedWhenThePlayerCannotPay() {
    data.performChange(
        ChangeFactory.changeResourcesChange(
            germans, data.getResourceList().getResourceOrThrow(Constants.PUS), -pus()));

    assertThat(moveDelegate.repairDuringCombatMove(fullAirfieldRepair()))
        .isEqualTo(I18n.text("rules.PurchaseDelegate.notEnoughResources"));
  }

  @Test
  void repairsMadeAreKeptInSaves() {
    assertThat(moveDelegate.repairDuringCombatMove(fullAirfieldRepair())).isNull();

    final MoveDelegate loaded = new MoveDelegate();
    loaded.initialize("move", "Combat Move");
    loaded.loadState(moveDelegate.saveState());

    assertThat(loaded.getRepairsMadeDuringCombatMove()).hasSize(1);
  }
}
