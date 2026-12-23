package games.strategy.triplea.ui;

import com.google.common.base.Preconditions;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.triplea.java.collections.IntegerMap;

/** How many ships of each type bombard each territory from one sea zone, and how many still can. */
class BombardmentAllocation {
  private final List<Unit> ships;
  private final IntegerMap<UnitType> shipCounts = new IntegerMap<>();
  private final Map<Territory, IntegerMap<UnitType>> assigned = new LinkedHashMap<>();
  private final Map<Territory, Integer> shipLimits;

  /**
   * @param shipLimits the most ships that may bombard a territory; a territory without an entry
   *     takes any number
   */
  BombardmentAllocation(
      final Collection<Unit> ships,
      final Collection<Territory> targets,
      final Map<Territory, Integer> shipLimits) {
    this.ships = List.copyOf(ships);
    this.shipLimits = Map.copyOf(shipLimits);
    ships.forEach(ship -> shipCounts.add(ship.getType(), 1));
    targets.forEach(target -> assigned.put(target, new IntegerMap<>()));
  }

  Set<UnitType> getShipTypes() {
    return shipCounts.keySet();
  }

  Set<Territory> getTargets() {
    return assigned.keySet();
  }

  int getShipCount(final UnitType type) {
    return shipCounts.getInt(type);
  }

  Optional<Integer> getShipLimit(final Territory target) {
    return Optional.ofNullable(shipLimits.get(target));
  }

  void setAssigned(final Territory target, final UnitType type, final int count) {
    Preconditions.checkArgument(count >= 0 && count <= getMaxAssignable(target, type));
    assigned.get(target).put(type, count);
  }

  /** The most ships of this type the target can have while every other assignment stays put. */
  int getMaxAssignable(final Territory target, final UnitType type) {
    final int spareRoom =
        getShipLimit(target)
            .map(limit -> Math.max(0, limit - getTotalAssigned(target)))
            .orElse(Integer.MAX_VALUE);
    return assigned.get(target).getInt(type) + Math.min(getUnassigned(type), spareRoom);
  }

  int getTotalAssigned(final Territory target) {
    return assigned.get(target).totalValues();
  }

  int getUnassigned(final UnitType type) {
    return getShipCount(type)
        - assigned.values().stream().mapToInt(counts -> counts.getInt(type)).sum();
  }

  /** Picks which ships go where; ships that do not bombard are absent from the result. */
  Map<Unit, Territory> toShipTargets() {
    final Map<Unit, Territory> shipTargets = new HashMap<>();
    assigned.forEach(
        (target, counts) ->
            counts
                .entrySet()
                .forEach(
                    count ->
                        ships.stream()
                            .filter(ship -> ship.getType().equals(count.getKey()))
                            .filter(ship -> !shipTargets.containsKey(ship))
                            .limit(count.getValue())
                            .toList()
                            .forEach(ship -> shipTargets.put(ship, target))));
    return shipTargets;
  }
}
