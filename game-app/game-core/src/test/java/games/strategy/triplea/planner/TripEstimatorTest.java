package games.strategy.triplea.planner;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.triplea.planner.PlannedTrip.Stop;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TripEstimatorTest {
  private final UUID infantry = UUID.randomUUID();
  private final UUID tank = UUID.randomUUID();
  private final UUID transport = UUID.randomUUID();

  /**
   * Each step costs 1, or 2 into 'Hills'. Territories whose name starts with 'Sea' are water, and
   * there is a transport now where it says 'Port'.
   */
  private record Points(Map<UUID, Integer> left, Map<UUID, Integer> perTurn, Set<UUID> landUnits)
      implements MovementPoints {
    @Override
    public boolean isSeaTransport(final UUID unit) {
      return !isLandUnit(unit);
    }

    @Override
    public boolean hasSeaTransport(final String seaZone, final UUID troops) {
      return seaZone.endsWith("Port");
    }

    @Override
    public boolean isWater(final String territory) {
      return territory.startsWith("Sea");
    }

    @Override
    public boolean isLandUnit(final UUID unit) {
      return landUnits.contains(unit);
    }

    @Override
    public BigDecimal left(final UUID unit) {
      return BigDecimal.valueOf(left.get(unit));
    }

    @Override
    public BigDecimal perTurn(final UUID unit) {
      return BigDecimal.valueOf(perTurn.get(unit));
    }

    @Override
    public boolean hasMoved(final UUID unit) {
      return left.get(unit) < perTurn.get(unit);
    }

    @Override
    public boolean canEnterWithAnyMovementLeft() {
      return true;
    }

    @Override
    public List<BigDecimal> stepCosts(final UUID unit, final List<String> route) {
      return route.stream()
          .skip(1)
          .map(name -> name.startsWith("Hills") ? BigDecimal.TWO : BigDecimal.ONE)
          .toList();
    }
  }

  @Test
  void splitsALongRouteIntoTurns() {
    final TurnPlan plan = TurnPlan.EMPTY.withMove(Set.of(tank), List.of("A", "B", "C", "D"));
    final Points points = new Points(Map.of(tank, 2), Map.of(tank, 2), Set.of(tank));

    final PlannedTrip trip = TripEstimator.estimate(plan, points).getFirst();

    assertThat(trip.stops()).containsExactly(new Stop(2, 1), new Stop(3, 2));
    assertThat(trip.legThisTurn()).contains(new Leg(Set.of(tank), List.of("A", "B", "C")));
  }

  @Test
  void landUnitsBoardATransportOnlyAsTheirFirstStepOfATurn() {
    final Points points = new Points(Map.of(tank, 2), Map.of(tank, 2), Set.of(tank));
    final TurnPlan inOneMove = TurnPlan.EMPTY.withMove(Set.of(tank), List.of("A", "B", "Sea"));
    final TurnPlan toTheCoast = TurnPlan.EMPTY.withMove(Set.of(tank), List.of("A", "B"));
    final TurnPlan inTwoMoves =
        toTheCoast.withMoveAfter(
            Set.of(toTheCoast.moves().getFirst().id()), Set.of(tank), List.of("B", "Sea"));

    assertThat(TripEstimator.estimate(inOneMove, points).getFirst().stops())
        .containsExactly(new Stop(1, 1), new Stop(2, 2));
    assertThat(TripEstimator.estimate(inTwoMoves, points).getLast().stops())
        .containsExactly(new Stop(1, 2));
  }

  @Test
  void stepsCanCostMoreThanIsLeftIfTheMapAllowsIt() {
    final TurnPlan plan = TurnPlan.EMPTY.withMove(Set.of(infantry), List.of("A", "Hills", "B"));
    final Points points = new Points(Map.of(infantry, 1), Map.of(infantry, 1), Set.of(infantry));

    assertThat(TripEstimator.estimate(plan, points).getFirst().stops())
        .containsExactly(new Stop(1, 1), new Stop(2, 2));
  }

  @Test
  void unitsThatAlreadyMovedLeaveNextTurn() {
    final TurnPlan plan = TurnPlan.EMPTY.withMove(Set.of(tank), List.of("A", "B"));
    final Points points = new Points(Map.of(tank, 0), Map.of(tank, 2), Set.of(tank));

    final PlannedTrip trip = TripEstimator.estimate(plan, points).getFirst();

    assertThat(trip.stops()).containsExactly(new Stop(1, 2));
    assertThat(trip.legThisTurn()).isEmpty();
  }

  @Test
  void aGroupIsAsFastAsItsSlowestUnit() {
    final TurnPlan plan = TurnPlan.EMPTY.withMove(Set.of(tank, infantry), List.of("A", "B", "C"));
    final Points points =
        new Points(
            Map.of(tank, 2, infantry, 1), Map.of(tank, 2, infantry, 1), Set.of(tank, infantry));

    assertThat(TripEstimator.estimate(plan, points).getFirst().stops())
        .containsExactly(new Stop(1, 1), new Stop(2, 2));
  }

  @Test
  void unitsThatCannotMoveNeverArrive() {
    final TurnPlan plan = TurnPlan.EMPTY.withMove(Set.of(tank), List.of("A", "B"));
    final Points points = new Points(Map.of(tank, 0), Map.of(tank, 0), Set.of(tank));

    assertThat(TripEstimator.estimate(plan, points).getFirst().stops()).isEmpty();
  }

  @Test
  void aNextMoveUsesTheMovementThatIsLeft() {
    final TurnPlan first = TurnPlan.EMPTY.withMove(Set.of(tank), List.of("A", "B"));
    final TurnPlan plan =
        first.withMoveAfter(
            Set.of(first.moves().getFirst().id()), Set.of(tank), List.of("B", "C", "D", "E"));
    final Points points = new Points(Map.of(tank, 2), Map.of(tank, 2), Set.of(tank));

    assertThat(TripEstimator.estimate(plan, points).getLast().stops())
        .containsExactly(new Stop(1, 1), new Stop(3, 2));
  }

  @Test
  void cargoIsLoadedSailsAndLandsInOneTurnThenStops() {
    final TurnPlan load = TurnPlan.EMPTY.withMove(Set.of(infantry), List.of("A", "Sea 1"));
    final TurnPlan sail =
        load.withMoveAfter(
            Set.of(load.moves().getFirst().id()),
            Set.of(infantry, transport),
            List.of("Sea 1", "Sea 2", "Sea 3"));
    final TurnPlan land =
        sail.withMoveAfter(
            Set.of(sail.moves().getLast().id()), Set.of(infantry), List.of("Sea 3", "B"));
    final TurnPlan plan =
        land.withMoveAfter(
            Set.of(land.moves().getLast().id()), Set.of(infantry), List.of("B", "C"));
    final Points points =
        new Points(
            Map.of(infantry, 1, transport, 2), Map.of(infantry, 1, transport, 2), Set.of(infantry));

    assertThat(TripEstimator.estimate(plan, points))
        .extracting(PlannedTrip::stops)
        .containsExactly(
            List.of(new Stop(1, 1)),
            List.of(new Stop(2, 1)),
            List.of(new Stop(1, 1)),
            List.of(new Stop(1, 2)));
  }

  @Test
  void troopsThatLandGoOnInTheNextTurn() {
    final TurnPlan plan = TurnPlan.EMPTY.withMove(Set.of(tank), List.of("Sea", "A", "B", "C", "D"));
    final Points points = new Points(Map.of(tank, 2), Map.of(tank, 2), Set.of(tank));

    assertThat(TripEstimator.estimate(plan, points).getFirst().stops())
        .containsExactly(new Stop(1, 1), new Stop(3, 2), new Stop(4, 3));
  }

  @Test
  void bonusMovementDoesNotLetLandUnitsBoardAfterAStep() {
    final Points points = new Points(Map.of(infantry, 2), Map.of(infantry, 1), Set.of(infantry));
    final TurnPlan inOneMove = TurnPlan.EMPTY.withMove(Set.of(infantry), List.of("A", "B", "Sea"));
    final TurnPlan toTheCoast = TurnPlan.EMPTY.withMove(Set.of(infantry), List.of("A", "B"));
    final TurnPlan inTwoMoves =
        toTheCoast.withMoveAfter(
            Set.of(toTheCoast.moves().getFirst().id()), Set.of(infantry), List.of("B", "Sea"));

    assertThat(TripEstimator.estimate(inOneMove, points).getFirst().stops())
        .containsExactly(new Stop(1, 1), new Stop(2, 2));
    assertThat(TripEstimator.estimate(inTwoMoves, points).getLast().stops())
        .containsExactly(new Stop(1, 2));
  }

  @Test
  void troopsLoadInTheTurnInWhichTheirTransportArrives() {
    final TurnPlan load = TurnPlan.EMPTY.withMove(Set.of(infantry), List.of("A", "Sea 4"));
    final TurnPlan arrive =
        load.withMove(Set.of(transport), List.of("Sea 1", "Sea 2", "Sea 3", "Sea 4"));
    final TurnPlan plan =
        arrive.withMoveAfter(
            arrive.moves().stream().map(PlannedMove::id).collect(Collectors.toSet()),
            Set.of(infantry, transport),
            List.of("Sea 4", "Sea 5"));
    final Points points =
        new Points(
            Map.of(infantry, 1, transport, 2), Map.of(infantry, 1, transport, 2), Set.of(infantry));

    final List<PlannedTrip> trips = TripEstimator.estimate(plan, points);

    assertThat(trips)
        .extracting(PlannedTrip::stops)
        .containsExactly(
            List.of(new Stop(1, 2)),
            List.of(new Stop(2, 1), new Stop(3, 2)),
            List.of(new Stop(1, 2)));
    assertThat(trips.getFirst().transports()).containsExactly(transport);
  }

  @ParameterizedTest
  @CsvSource({"Sea 3, 2", "Sea 3 Port, 1"})
  void troopsThatOnlyCrossTheSeaZoneWaitIfNoTransportIsThereYet(
      final String seaZone, final int turn) {
    final TurnPlan load = TurnPlan.EMPTY.withMove(Set.of(infantry), List.of("A", seaZone));
    final TurnPlan land =
        load.withMoveAfter(
            Set.of(load.moves().getFirst().id()), Set.of(infantry), List.of(seaZone, "B"));
    final TurnPlan plan = land.withMove(Set.of(transport), List.of("Sea 1", "Sea 2", seaZone));
    final Points points =
        new Points(
            Map.of(infantry, 1, transport, 1), Map.of(infantry, 1, transport, 1), Set.of(infantry));

    assertThat(TripEstimator.estimate(plan, points).getFirst().stops())
        .containsExactly(new Stop(1, turn));
  }

  @Test
  void movesThatWaitForEachOtherStillGetAnEstimate() {
    final UUID otherTransport = UUID.randomUUID();
    final PlannedMove load =
        new PlannedMove(UUID.randomUUID(), Set.of(infantry, tank), List.of("A", "Sea 1"));
    final PlannedMove bringOtherTransport =
        new PlannedMove(
            UUID.randomUUID(), Set.of(infantry, otherTransport), List.of("Sea 2", "Sea 1"));
    final PlannedMove sail =
        new PlannedMove(UUID.randomUUID(), Set.of(tank, otherTransport), List.of("Sea 1", "Sea 3"));
    final Map<UUID, Integer> movement = Map.of(infantry, 1, tank, 1, otherTransport, 2);

    assertThat(
            TripEstimator.estimate(
                new TurnPlan(List.of(load, bringOtherTransport, sail), Map.of()),
                new Points(movement, movement, Set.of(infantry, tank))))
        .hasSize(3);
  }
}
