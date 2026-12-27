package games.strategy.triplea.planner;

import games.strategy.triplea.planner.PlannedTrip.Stop;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * Estimates in which turn units get where. It only counts movement points: a battle or a blocked
 * way can stop the units earlier.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
class TripEstimator {
  /** When a unit is ready for its next move, and with how much movement. */
  private record Ready(int turn, BigDecimal movement, boolean hasMoved) {}

  private record Arrival(
      List<Stop> stops,
      int turn,
      Map<UUID, BigDecimal> movementLeft,
      boolean hasMoved,
      Set<UUID> transports) {}

  /**
   * @param turn The one in which the last of them is there.
   */
  private record Boarding(Set<UUID> transports, int turn) {
    private static final Boarding NONE = new Boarding(Set.of(), 1);
  }

  private final List<PlannedMove> moves;
  private final MovementPoints points;
  private final Map<Integer, Arrival> arrivalsByMove = new HashMap<>();

  static List<PlannedTrip> estimate(final TurnPlan plan, final MovementPoints points) {
    final TripEstimator estimator = new TripEstimator(plan.moves(), points);
    return IntStream.range(0, plan.moves().size()).mapToObj(estimator::estimate).toList();
  }

  private PlannedTrip estimate(final int index) {
    final Arrival arrival = arrive(index);
    return new PlannedTrip(moves.get(index), arrival.stops(), arrival.transports());
  }

  private Arrival arrive(final int index) {
    if (!arrivalsByMove.containsKey(index)) {
      // Moves can wait for each other in a plan that is impossible. This ends the circle.
      arrivalsByMove.put(index, new Arrival(List.of(), 1, Map.of(), false, Set.of()));
      arrivalsByMove.put(index, travel(index));
    }
    return arrivalsByMove.get(index);
  }

  /** Returns when the unit can start this move, after its earlier ones. */
  private Ready getReady(final UUID unit, final int index) {
    return IntStream.iterate(index - 1, i -> i >= 0, i -> i - 1)
        .filter(i -> moves.get(i).units().contains(unit))
        .mapToObj(this::arrive)
        .findFirst()
        .map(
            arrival ->
                new Ready(
                    arrival.turn(),
                    arrival.movementLeft().getOrDefault(unit, points.perTurn(unit)),
                    arrival.hasMoved()))
        .orElseGet(() -> new Ready(1, points.left(unit), points.hasMoved(unit)));
  }

  /** The transports can come later in the plan than the troops that wait for them. */
  private Boarding getBoarding(final int index) {
    final PlannedMove move = moves.get(index);
    if (points.isWater(move.start())
        || !points.isWater(move.end())
        || move.units().stream().noneMatch(points::isLandUnit)) {
      return Boarding.NONE;
    }
    final Set<UUID> transports = new HashSet<>();
    int turn = 1;
    for (final UUID unit : move.units()) {
      final OptionalInt next =
          IntStream.range(index + 1, moves.size())
              .filter(i -> moves.get(i).units().contains(unit))
              .findFirst();
      if (next.isPresent()) {
        for (final UUID transport : getTransports(moves.get(next.getAsInt()))) {
          transports.add(transport);
          turn = Math.max(turn, getReady(transport, next.getAsInt()).turn());
        }
      }
    }
    return transports.isEmpty() ? getBoardingWithoutSailing(move) : new Boarding(transports, turn);
  }

  /** Troops that only cross the sea zone take any transport, so the first one that gets there. */
  private Boarding getBoardingWithoutSailing(final PlannedMove move) {
    if (points.hasSeaTransport(move.end(), move.units().iterator().next())) {
      return Boarding.NONE;
    }
    return IntStream.range(0, moves.size())
        .filter(i -> moves.get(i).end().equals(move.end()))
        .filter(i -> !getTransports(moves.get(i)).isEmpty())
        .mapToObj(i -> new Boarding(getTransports(moves.get(i)), arrive(i).turn()))
        .min(Comparator.comparingInt(Boarding::turn))
        .orElse(Boarding.NONE);
  }

  private Set<UUID> getTransports(final PlannedMove move) {
    return move.units().stream().filter(points::isSeaTransport).collect(Collectors.toSet());
  }

  /** The units travel together, so they wait for the last one to be ready, and for the slowest. */
  private Arrival travel(final int index) {
    final PlannedMove move = moves.get(index);
    final Boarding boarding = getBoarding(index);
    final Map<UUID, Ready> ready =
        move.units().stream()
            .collect(Collectors.toMap(Function.identity(), unit -> getReady(unit, index)));
    final int firstTurn =
        Math.max(boarding.turn(), ready.values().stream().mapToInt(Ready::turn).max().orElse(1));
    final Map<UUID, BigDecimal> movement = new HashMap<>();
    ready.forEach(
        (unit, unitReady) ->
            movement.put(
                unit, unitReady.turn() == firstTurn ? unitReady.movement() : points.perTurn(unit)));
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
            .map(ready::get)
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
    return new Arrival(stops, turn, movement, hasMoved, boarding.transports());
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
