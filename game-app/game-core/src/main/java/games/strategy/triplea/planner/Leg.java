package games.strategy.triplea.planner;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** A move that is made in one go: units, and the names of the territories from start to end. */
public record Leg(Set<UUID> units, List<String> route) {
  public Leg {
    units = Set.copyOf(units);
    route = List.copyOf(route);
  }

  String start() {
    return route.getFirst();
  }

  String end() {
    return route.getLast();
  }
}
