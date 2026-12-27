package games.strategy.triplea.planner;

import com.google.common.collect.Sets;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitsList;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.util.TransportUtils;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import lombok.experimental.UtilityClass;
import org.triplea.java.collections.CollectionUtils;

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
   * Finds sea transports for troops: the ones they are on, otherwise as few as possible of the
   * player's transports that will be in the sea zone.
   *
   * @param locations Where each unit will be.
   */
  static Collection<Unit> findTransports(
      final Collection<Unit> troops,
      final String seaZone,
      final Map<UUID, String> locations,
      final UnitsList units) {
    final Set<Unit> boarded =
        troops.stream()
            .map(Unit::getTransportedBy)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
    if (!boarded.isEmpty()) {
      return boarded;
    }
    final Predicate<Unit> isOwnTransport =
        Matches.unitIsSeaTransport()
            .and(Matches.unitIsOwnedBy(CollectionUtils.getAny(troops).getOwner()));
    final List<Unit> transports =
        locations.entrySet().stream()
            .filter(location -> location.getValue().equals(seaZone))
            .map(location -> units.get(location.getKey()))
            .filter(isOwnTransport)
            .toList();
    return Set.copyOf(
        TransportUtils.mapTransportsToLoadUsingMinTransports(troops, transports).values());
  }
}
