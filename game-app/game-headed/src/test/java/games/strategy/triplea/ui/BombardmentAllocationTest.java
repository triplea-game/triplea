package games.strategy.triplea.ui;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.battleship;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.italians;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.unitType;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BombardmentAllocationTest {
  private final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
  private final Territory egypt = territory("Egypt", gameData);
  private final Territory transJordan = territory("Trans-Jordan", gameData);
  private final UnitType battleship = battleship(gameData);
  private final UnitType cruiser = unitType("cruiser", gameData);

  private List<Unit> ships(final int battleships, final int cruisers) {
    final List<Unit> ships = new ArrayList<>(battleship.create(battleships, italians(gameData)));
    ships.addAll(cruiser.create(cruisers, italians(gameData)));
    return ships;
  }

  @Test
  void shipsAssignedToOneTerritoryAreNoLongerAvailableToAnother() {
    final var allocation =
        new BombardmentAllocation(ships(3, 1), List.of(egypt, transJordan), Map.of(), Map.of());

    allocation.setAssigned(egypt, battleship, 2);

    assertThat(allocation.getUnassigned(battleship)).isEqualTo(1);
    assertThat(allocation.getMaxAssignable(transJordan, battleship)).isEqualTo(1);
    assertThat(allocation.getMaxAssignable(egypt, battleship)).isEqualTo(3);
    assertThat(allocation.getMaxAssignable(transJordan, cruiser)).isEqualTo(1);
  }

  @Test
  void shipLimitIsSharedByAllShipTypes() {
    final var allocation =
        new BombardmentAllocation(
            ships(2, 2), List.of(egypt, transJordan), Map.of(egypt, 3), Map.of());

    allocation.setAssigned(egypt, battleship, 2);

    assertThat(allocation.getMaxAssignable(egypt, cruiser)).isEqualTo(1);
    assertThat(allocation.getMaxAssignable(transJordan, cruiser)).isEqualTo(2);
  }

  @Test
  void shipTargetsMatchTheCountsAndLeaveOutUnassignedShips() {
    final List<Unit> ships = ships(3, 2);
    final var allocation =
        new BombardmentAllocation(ships, List.of(egypt, transJordan), Map.of(), Map.of());

    allocation.setAssigned(egypt, battleship, 1);
    allocation.setAssigned(transJordan, battleship, 2);
    allocation.setAssigned(transJordan, cruiser, 1);

    assertThat(allocation.toShipTargets())
        .isEqualTo(
            Map.of(
                ships.get(0), egypt,
                ships.get(1), transJordan,
                ships.get(2), transJordan,
                ships.get(3), transJordan));
  }

  @Test
  void loweringACountReleasesTheShip() {
    final var allocation =
        new BombardmentAllocation(ships(1, 0), List.of(egypt, transJordan), Map.of(), Map.of());

    allocation.setAssigned(egypt, battleship, 1);
    allocation.setAssigned(egypt, battleship, 0);

    assertThat(allocation.getMaxAssignable(transJordan, battleship)).isEqualTo(1);
    assertThat(allocation.toShipTargets()).isEmpty();
  }

  @Test
  void startsWithTheChosenTargetsOfItsOwnShips() {
    final List<Unit> ships = ships(3, 0);
    final var allocation =
        new BombardmentAllocation(
            ships.subList(1, 3),
            List.of(egypt, transJordan),
            Map.of(),
            Map.of(ships.get(0), egypt, ships.get(1), transJordan));

    assertThat(allocation.getUnassigned(battleship)).isEqualTo(1);
    assertThat(allocation.toShipTargets()).isEqualTo(Map.of(ships.get(1), transJordan));
  }

  @Test
  void limitIsTheAttackersLandedUnitsLessTheShipsThatAlreadyBombard() {
    final List<Unit> landed = infantry(gameData).create(3, italians(gameData));
    landed.forEach(unit -> unit.setWasAmphibious(true));
    final List<Unit> landedAlly = infantry(gameData).create(1, germans(gameData));
    landedAlly.forEach(unit -> unit.setWasAmphibious(true));
    addTo(egypt, landed);
    addTo(egypt, landedAlly);
    addTo(egypt, infantry(gameData).create(1, italians(gameData)));
    final List<Unit> ships = ships(2, 0);

    assertThat(
            BombardmentAllocation.getOneShipPerLandedUnitLimits(
                italians(gameData),
                ships.subList(1, 2),
                List.of(egypt, transJordan),
                Map.of(ships.get(0), egypt, ships.get(1), egypt)))
        .isEqualTo(Map.of(egypt, 2, transJordan, 0));
  }
}
