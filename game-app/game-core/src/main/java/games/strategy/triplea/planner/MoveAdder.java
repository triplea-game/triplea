package games.strategy.triplea.planner;

import com.google.common.collect.Sets;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.util.TransportUtils;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import lombok.experimental.UtilityClass;

/** Turns units and a route picked on the map into planned moves. */
@UtilityClass
class MoveAdder {
  record Travellers(Set<UUID> land, Set<UUID> sea, Set<UUID> air) {
    private Set<UUID> all() {
      return Sets.union(Sets.union(land, sea), air);
    }
  }

  /**
   * Adds the way of these units to the plan. Troops that go by sea load, sail and land in separate
   * moves, as the rules want it.
   *
   * @param arrivals The planned moves that bring the units to the start of the route.
   */
  static TurnPlan addMoves(
      final TurnPlan plan,
      final Set<UUID> arrivals,
      final Travellers travellers,
      final List<String> route,
      final Predicate<String> isWater) {
    if (travellers.land().isEmpty() || route.stream().noneMatch(isWater)) {
      return plan.withMoveAfter(arrivals, travellers.all(), route);
    }
    TurnPlan result =
        travellers.air().isEmpty() ? plan : plan.withMoveAfter(arrivals, travellers.air(), route);
    final Set<UUID> arrivalsSoFar = new HashSet<>(arrivals);
    for (final List<String> part : splitAtCoasts(route, isWater)) {
      final boolean isSailing = isWater.test(part.getFirst()) && isWater.test(part.getLast());
      final Set<UUID> units =
          isSailing ? Sets.union(travellers.land(), travellers.sea()) : travellers.land();
      result = result.withMoveAfter(arrivalsSoFar, units, part);
      arrivalsSoFar.add(result.moves().getLast().id());
    }
    return result;
  }

  /** Each step between land and water becomes a part of its own. */
  static List<List<String>> splitAtCoasts(
      final List<String> route, final Predicate<String> isWater) {
    final List<List<String>> parts = new ArrayList<>();
    int start = 0;
    for (int i = 1; i < route.size(); i++) {
      if (isWater.test(route.get(i - 1)) != isWater.test(route.get(i))) {
        if (i - 1 > start) {
          parts.add(route.subList(start, i));
        }
        parts.add(route.subList(i - 1, i + 1));
        start = i;
      }
    }
    if (start < route.size() - 1) {
      parts.add(route.subList(start, route.size()));
    }
    return parts;
  }

  /**
   * Finds sea transports for troops: the ones they are on, and as few as possible for the others.
   *
   * @param free The transports to use first.
   * @param all The transports to use for troops that do not fit on those.
   */
  static Collection<Unit> findTransports(
      final Collection<Unit> troops, final Collection<Unit> free, final Collection<Unit> all) {
    final Set<Unit> found = new HashSet<>();
    final List<Unit> waiting = new ArrayList<>();
    for (final Unit unit : troops) {
      if (unit.getTransportedBy() == null) {
        waiting.add(unit);
      } else {
        found.add(unit.getTransportedBy());
      }
    }
    for (final Collection<Unit> transports : List.of(free, all)) {
      final Map<Unit, Unit> transportsByUnit =
          TransportUtils.mapTransportsToLoadUsingMinTransports(waiting, transports);
      found.addAll(transportsByUnit.values());
      waiting.removeAll(transportsByUnit.keySet());
    }
    return found;
  }
}
