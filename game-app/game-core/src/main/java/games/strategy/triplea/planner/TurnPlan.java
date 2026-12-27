package games.strategy.triplea.planner;

import com.google.common.collect.Sets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.annotation.Nullable;

/**
 * What a player intends to do. The moves of one unit follow each other in the order of the list. A
 * plan says nothing about the rules: a move or a purchase may turn out to be impossible.
 *
 * @param purchase How often to use each production rule in the next purchase phase, by rule name.
 */
public record TurnPlan(List<PlannedMove> moves, Map<String, Integer> purchase) {
  public static final TurnPlan EMPTY = new TurnPlan(List.of(), Map.of());

  /** The parameters are null when read from a file that lacks them. */
  public TurnPlan(
      @Nullable final List<PlannedMove> moves, @Nullable final Map<String, Integer> purchase) {
    this.moves = moves == null ? List.of() : List.copyOf(moves);
    this.purchase = purchase == null ? Map.of() : Map.copyOf(purchase);
  }

  public boolean isEmpty() {
    return moves.isEmpty() && purchase.isEmpty();
  }

  public TurnPlan withPurchase(final Map<String, Integer> newPurchase) {
    return new TurnPlan(moves, newPurchase);
  }

  private TurnPlan withMoves(final List<PlannedMove> newMoves) {
    return new TurnPlan(newMoves, purchase);
  }

  /** Adds a move from where the units are now. It replaces everything planned for these units. */
  public TurnPlan withMove(final Set<UUID> units, final List<String> route) {
    return withMoveAfter(Set.of(), units, route);
  }

  /**
   * Adds a move from where earlier planned moves end. It replaces what was planned for these units
   * after those.
   *
   * @param arrivals The moves that bring the units to the start. Units that none of them brings are
   *     there now.
   */
  public TurnPlan withMoveAfter(
      final Set<UUID> arrivals, final Set<UUID> units, final List<String> route) {
    TurnPlan plan = this;
    for (final UUID unit : units) {
      plan = plan.cutOff(Set.of(unit), plan.indexAfter(arrivals, unit));
    }
    return plan.append(units, route);
  }

  private int indexAfter(final Set<UUID> arrivals, final UUID unit) {
    return IntStream.range(0, moves.size())
        .filter(i -> arrivals.contains(moves.get(i).id()) && moves.get(i).units().contains(unit))
        .map(i -> i + 1)
        .max()
        .orElse(0);
  }

  /** Removes the units from a move, and from the moves they would make after it. */
  public TurnPlan without(final UUID move, final Set<UUID> units) {
    return cutOff(units, indexOf(move));
  }

  /** Returns what is left to do after these moves were made on the board. */
  public TurnPlan afterMoving(final List<Leg> legs) {
    TurnPlan plan = this;
    for (final Leg leg : legs) {
      plan = plan.afterMoving(leg);
    }
    return plan;
  }

  private TurnPlan afterMoving(final Leg leg) {
    final Set<UUID> toMatch = new HashSet<>(leg.units());
    return withMoves(
        moves.stream()
            .flatMap(
                move -> {
                  final Set<UUID> moved = Set.copyOf(Sets.intersection(move.units(), toMatch));
                  // only the first move of a unit can be the one that was made
                  toMatch.removeAll(moved);
                  return startsWith(move.route(), leg.route())
                      ? split(move, moved, leg.route().size() - 1)
                      : Stream.of(move);
                })
            .toList());
  }

  /** Lets some units of a move take the first steps, and leaves out who has arrived. */
  private static Stream<PlannedMove> split(
      final PlannedMove move, final Set<UUID> moved, final int steps) {
    final List<String> routeLeft = move.route().subList(steps, move.route().size());
    return Stream.of(
            move.withUnits(Sets.difference(move.units(), moved)),
            new PlannedMove(move.id(), routeLeft.size() > 1 ? moved : Set.of(), routeLeft))
        .filter(part -> !part.units().isEmpty());
  }

  /**
   * Leaves out units that will not be where their move starts, because they are lost or went
   * elsewhere, and moves without any units left.
   *
   * @param locations The territory of each unit on the board.
   */
  public TurnPlan keepReachable(final Map<UUID, String> locations) {
    final Map<UUID, String> planned = new HashMap<>(locations);
    final List<PlannedMove> kept = new ArrayList<>();
    for (final PlannedMove move : moves) {
      final Set<UUID> units =
          move.units().stream()
              .filter(unit -> move.start().equals(planned.get(unit)))
              .collect(Collectors.toSet());
      if (!units.isEmpty()) {
        kept.add(move.withUnits(units));
        units.forEach(unit -> planned.put(unit, move.end()));
      }
    }
    return withMoves(kept);
  }

  /** Returns where each unit will be after its last move, given where they are now. */
  Map<UUID, String> getLocationsAfter(final Map<UUID, String> locations) {
    final Map<UUID, String> planned = new HashMap<>(locations);
    for (final PlannedMove move : moves) {
      move.units().forEach(unit -> planned.replace(unit, move.start(), move.end()));
    }
    return planned;
  }

  private TurnPlan append(final Set<UUID> units, final List<String> route) {
    return withMoves(
        Stream.concat(moves.stream(), Stream.of(new PlannedMove(UUID.randomUUID(), units, route)))
            .toList());
  }

  /** Removes the units from the moves at the index and after it. */
  private TurnPlan cutOff(final Collection<UUID> units, final int index) {
    return withMoves(
        IntStream.range(0, moves.size())
            .mapToObj(
                i -> {
                  final PlannedMove move = moves.get(i);
                  return i < index
                      ? move
                      : move.withUnits(Sets.difference(move.units(), Set.copyOf(units)));
                })
            .filter(move -> !move.units().isEmpty())
            .toList());
  }

  private int indexOf(final UUID move) {
    return IntStream.range(0, moves.size())
        .filter(i -> moves.get(i).id().equals(move))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Not in the plan: " + move));
  }

  private static boolean startsWith(final List<String> route, final List<String> firstPart) {
    return route.size() >= firstPart.size() && route.subList(0, firstPart.size()).equals(firstPart);
  }
}
