package games.strategy.triplea.ai.pro.util;

import static games.strategy.triplea.delegate.GameDataTestUtil.americans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.util.ProTransportPlanner.Landing;
import games.strategy.triplea.ai.pro.util.ProTransportPlanner.Pile;
import games.strategy.triplea.ai.pro.util.ProTransportPlanner.Ship;
import games.strategy.triplea.ai.pro.util.ProTransportPlanner.Trip;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

class ProTransportPlannerTest {
  private static final int MAX_TURNS = 4;

  private final GameData gameData = TestMapGameData.LHTR.getGameData();
  private final Territory easternUs = territory("Eastern United States", gameData);
  private final Territory easternCanada = territory("Eastern Canada", gameData);
  private final Territory unitedKingdom = territory("United Kingdom", gameData);

  @Test
  void aTransportFarFromTheFrontFetchesTheCargoAtHome() {
    final Ship ship = shipNextTo(unitedKingdom);

    final List<Trip> trips = plan(List.of(ship), List.of(pile(easternUs, 2, 0)), landing(5));

    assertThat(trips)
        .singleElement()
        .satisfies(
            trip -> {
              assertThat(trip.pile().land()).isEqualTo(easternUs);
              assertThat(trip.cargo()).hasSize(2);
              assertThat(trip.turns()).isGreaterThan(1);
            });
  }

  @Test
  void twoTransportsSplitTwoPilesInsteadOfBothSailingForOne() {
    final List<Trip> trips =
        plan(
            List.of(shipNextTo(easternUs), shipNextTo(easternUs)),
            List.of(pile(easternUs, 2, 0), pile(easternCanada, 2, 0)),
            landing(5));

    assertThat(trips)
        .extracting(trip -> trip.pile().land())
        .containsExactlyInAnyOrder(easternUs, easternCanada);
  }

  @Test
  void unitsAlreadyWhereTheyAreWorthMoreStayPut() {
    final List<Trip> trips =
        plan(List.of(shipNextTo(easternUs)), List.of(pile(easternUs, 2, 6)), landing(5));

    assertThat(trips).isEmpty();
  }

  @Test
  void aShuttleBeatsALongVoyageThatGainsLittleMore() {
    final Landing shuttle = new Landing(easternCanada, zones(easternCanada), 5);
    final Landing voyage = new Landing(unitedKingdom, zones(unitedKingdom), 6);

    final List<Trip> trips =
        ProTransportPlanner.plan(
            List.of(shipNextTo(easternUs)),
            List.of(pile(easternUs, 2, 0)),
            List.of(shuttle, voyage),
            this::seaDistance,
            MAX_TURNS);

    assertThat(trips)
        .singleElement()
        .satisfies(trip -> assertThat(trip.landing()).isEqualTo(shuttle));
  }

  private List<Trip> plan(final List<Ship> ships, final List<Pile> piles, final Landing landing) {
    return ProTransportPlanner.plan(ships, piles, List.of(landing), this::seaDistance, MAX_TURNS);
  }

  private OptionalInt seaDistance(final Territory from, final Territory to) {
    final int distance = gameData.getMap().getDistance(from, to, Matches.territoryIsWater());
    return distance < 0 ? OptionalInt.empty() : OptionalInt.of(distance);
  }

  private Ship shipNextTo(final Territory land) {
    final Unit unit = transport(gameData).create(1, americans(gameData)).get(0);
    return new Ship(unit, zones(land).get(0), 2);
  }

  private Pile pile(final Territory land, final int infantry, final double value) {
    return new Pile(
        land, zones(land), infantry(gameData).create(infantry, americans(gameData)), value, 0);
  }

  private Landing landing(final double value) {
    return new Landing(unitedKingdom, zones(unitedKingdom), value);
  }

  private List<Territory> zones(final Territory land) {
    return List.copyOf(gameData.getMap().getNeighbors(land, Matches.territoryIsWater()));
  }
}
