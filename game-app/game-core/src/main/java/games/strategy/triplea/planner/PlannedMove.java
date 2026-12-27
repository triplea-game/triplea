package games.strategy.triplea.planner;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Units and the way they should go, over as many turns as that takes. Units that get separated on
 * the way are in moves of their own, with the same id.
 *
 * @param route The names of the territories, from start to end.
 */
public record PlannedMove(UUID id, Set<UUID> units, List<String> route) {
  public PlannedMove {
    units = Set.copyOf(units);
    route = List.copyOf(route);
  }

  String start() {
    return route.getFirst();
  }

  String end() {
    return route.getLast();
  }

  PlannedMove withUnits(final Collection<UUID> newUnits) {
    return new PlannedMove(id, Set.copyOf(newUnits), route);
  }
}
