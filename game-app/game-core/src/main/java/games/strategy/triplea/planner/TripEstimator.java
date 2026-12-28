package games.strategy.triplea.planner;

import games.strategy.triplea.planner.PlannedTrip.Stop;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.experimental.UtilityClass;

/**
 * Estimates in which turn units get where. It only counts movement points: a battle or a blocked
 * way can stop the units earlier.
 */
@UtilityClass
class TripEstimator {
  /** When a unit is ready for its next move, and with how much movement. */
  private record Ready(int turn, BigDecimal movement, boolean hasMoved) {}

  private record Arrival(
      List<Stop> stops, int turn, Map<UUID, BigDecimal> movementLeft, boolean hasMoved) {}

  static List<PlannedTrip> estimate(final TurnPlan plan, final MovementPoints points) {
    final Map<UUID, Ready> ready = new HashMap<>();
    final List<PlannedTrip> trips = new ArrayList<>();
    for (final PlannedMove move : plan.moves()) {
      final Arrival arrival = travel(move, ready, points);
      arrival
          .movementLeft()
          .forEach(
              (unit, movement) ->
                  ready.put(unit, new Ready(arrival.turn(), movement, arrival.hasMoved())));
      trips.add(new PlannedTrip(move, arrival.stops()));
    }
    return trips;
  }

  /** The units travel together, so they wait for the last one to be ready, and for the slowest. */
  private static Arrival travel(
      final PlannedMove move, final Map<UUID, Ready> ready, final MovementPoints points) {
    final Function<UUID, Ready> readyOrNow =
        unit -> ready.getOrDefault(unit, new Ready(1, points.left(unit), points.hasMoved(unit)));
    final int firstTurn =
        move.units().stream().mapToInt(unit -> readyOrNow.apply(unit).turn()).max().orElse(1);
    final Map<UUID, BigDecimal> movement = new HashMap<>();
    for (final UUID unit : move.units()) {
      final Ready unitReady = readyOrNow.apply(unit);
      movement.put(
          unit, unitReady.turn() == firstTurn ? unitReady.movement() : points.perTurn(unit));
    }
    final Map<UUID, List<BigDecimal>> costs =
        move.units().stream()
            .collect(Collectors.toMap(Function.identity(), unit -> stepCosts(unit, move, points)));

    final int steps = move.route().size() - 1;
    final List<Stop> stops = new ArrayList<>();
    int turn = firstTurn;
    int step = 0;
    boolean hasMoved =
        move.units().stream()
            .filter(points::isLandUnit)
            .map(readyOrNow)
            .anyMatch(unitReady -> unitReady.turn() == firstTurn && unitReady.hasMoved());
    while (true) {
      final int stepAtStartOfTurn = step;
      while (step < steps
          && canStep(move, costs, movement, step, points)
          && !(isLoading(move, step, points) && (step > stepAtStartOfTurn || hasMoved))) {
        for (final Map.Entry<UUID, List<BigDecimal>> cost : costs.entrySet()) {
          movement.merge(cost.getKey(), cost.getValue().get(step), BigDecimal::subtract);
        }
        if (isLanding(move, step, points)) {
          movement.replaceAll((unit, left) -> points.isLandUnit(unit) ? BigDecimal.ZERO : left);
        }
        step++;
      }
      if (step > stepAtStartOfTurn) {
        stops.add(new Stop(step, turn));
        hasMoved = true;
      }
      final boolean isStuck = step == stepAtStartOfTurn && turn > firstTurn;
      if (step == steps || isStuck) {
        break;
      }
      turn++;
      hasMoved = false;
      movement.replaceAll((unit, left) -> points.perTurn(unit));
    }
    return new Arrival(stops, turn, movement, hasMoved);
  }

  /** The game doesn't check the movement of cargo, which sailing can bring below 0. */
  private static boolean canStep(
      final PlannedMove move,
      final Map<UUID, List<BigDecimal>> costs,
      final Map<UUID, BigDecimal> movement,
      final int step,
      final MovementPoints points) {
    return costs.entrySet().stream()
        .allMatch(
            cost -> {
              final BigDecimal left = movement.get(cost.getKey());
              return isCargo(cost.getKey(), move, step, points)
                  || left.compareTo(cost.getValue().get(step)) >= 0
                  || (points.canEnterWithAnyMovementLeft() && left.signum() > 0);
            });
  }

  /** Land units at sea are cargo: they sail and land without using movement. */
  private static List<BigDecimal> stepCosts(
      final UUID unit, final PlannedMove move, final MovementPoints points) {
    final List<BigDecimal> costs = new ArrayList<>(points.stepCosts(unit, move.route()));
    for (int step = 0; step < costs.size(); step++) {
      if (isCargo(unit, move, step, points)) {
        costs.set(step, BigDecimal.ZERO);
      }
    }
    return costs;
  }

  private static boolean isCargo(
      final UUID unit, final PlannedMove move, final int step, final MovementPoints points) {
    return points.isLandUnit(unit) && points.isWater(move.route().get(step));
  }

  /** Land units can only board a transport as their first step of a turn. */
  private static boolean isLoading(
      final PlannedMove move, final int step, final MovementPoints points) {
    return !points.isWater(move.route().get(step))
        && points.isWater(move.route().get(step + 1))
        && move.units().stream().anyMatch(points::isLandUnit);
  }

  private static boolean isLanding(
      final PlannedMove move, final int step, final MovementPoints points) {
    return points.isWater(move.route().get(step)) && !points.isWater(move.route().get(step + 1));
  }
}
