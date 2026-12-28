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
  private record Ready(int turn, BigDecimal movement) {}

  private record Arrival(List<Stop> stops, int turn, Map<UUID, BigDecimal> movementLeft) {}

  static List<PlannedTrip> estimate(final TurnPlan plan, final MovementPoints points) {
    final Map<UUID, Ready> ready = new HashMap<>();
    final List<PlannedTrip> trips = new ArrayList<>();
    for (final PlannedMove move : plan.moves()) {
      final Arrival arrival = travel(move, ready, points);
      arrival
          .movementLeft()
          .forEach((unit, movement) -> ready.put(unit, new Ready(arrival.turn(), movement)));
      trips.add(new PlannedTrip(move, arrival.stops()));
    }
    return trips;
  }

  /** The units travel together, so they wait for the last one to be ready, and for the slowest. */
  private static Arrival travel(
      final PlannedMove move, final Map<UUID, Ready> ready, final MovementPoints points) {
    final Function<UUID, Ready> readyOrNow =
        unit -> ready.getOrDefault(unit, new Ready(1, points.left(unit)));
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
    while (true) {
      final int stepAtStartOfTurn = step;
      while (step < steps
          && canStep(costs, movement, step, points)
          && !(isLoading(move, step, points)
              && (step > stepAtStartOfTurn || hasMoved(move, movement, points)))) {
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
      }
      final boolean isStuck = step == stepAtStartOfTurn && turn > firstTurn;
      if (step == steps || isStuck) {
        break;
      }
      turn++;
      movement.replaceAll((unit, left) -> points.perTurn(unit));
    }
    return new Arrival(stops, turn, movement);
  }

  private static boolean canStep(
      final Map<UUID, List<BigDecimal>> costs,
      final Map<UUID, BigDecimal> movement,
      final int step,
      final MovementPoints points) {
    return costs.entrySet().stream()
        .allMatch(
            cost -> {
              final BigDecimal left = movement.get(cost.getKey());
              return left.compareTo(cost.getValue().get(step)) >= 0
                  || (points.canEnterWithAnyMovementLeft() && left.signum() > 0);
            });
  }

  /** Land units at sea are cargo: they sail and land without using movement. */
  private static List<BigDecimal> stepCosts(
      final UUID unit, final PlannedMove move, final MovementPoints points) {
    final List<BigDecimal> costs = new ArrayList<>(points.stepCosts(unit, move.route()));
    if (points.isLandUnit(unit)) {
      for (int step = 0; step < costs.size(); step++) {
        if (points.isWater(move.route().get(step))) {
          costs.set(step, BigDecimal.ZERO);
        }
      }
    }
    return costs;
  }

  /** Land units can only board a transport as their first step of a turn. */
  private static boolean isLoading(
      final PlannedMove move, final int step, final MovementPoints points) {
    return !points.isWater(move.route().get(step))
        && points.isWater(move.route().get(step + 1))
        && move.units().stream().anyMatch(points::isLandUnit);
  }

  private static boolean hasMoved(
      final PlannedMove move, final Map<UUID, BigDecimal> movement, final MovementPoints points) {
    return move.units().stream()
        .filter(points::isLandUnit)
        .anyMatch(unit -> movement.get(unit).compareTo(points.perTurn(unit)) < 0);
  }

  private static boolean isLanding(
      final PlannedMove move, final int step, final MovementPoints points) {
    return points.isWater(move.route().get(step)) && !points.isWater(move.route().get(step + 1));
  }
}
