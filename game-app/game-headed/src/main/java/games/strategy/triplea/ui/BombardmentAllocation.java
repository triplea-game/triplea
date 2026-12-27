package games.strategy.triplea.ui;

import com.google.common.base.Preconditions;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.delegate.Matches;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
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
   * @param chosenTargets the assignments to start with; ships not in {@code ships} are ignored
   */
  BombardmentAllocation(
      final Collection<Unit> ships,
      final Collection<Territory> targets,
      final Map<Territory, Integer> shipLimits,
      final Map<Unit, Territory> chosenTargets) {
    this.ships = List.copyOf(ships);
    this.shipLimits = Map.copyOf(shipLimits);
    ships.forEach(ship -> shipCounts.add(ship.getType(), 1));
    targets.forEach(target -> assigned.put(target, new IntegerMap<>()));
    ships.stream()
        .filter(chosenTargets::containsKey)
        .forEach(ship -> assigned.get(chosenTargets.get(ship)).add(ship.getType(), 1));
  }

  /**
   * One ship per unit the attacker landed, less the ships that already bombard the territory: those
   * with a chosen target that are not in {@code ships}. The host enforces the same limit, but also
   * counts ships from other sea zones, which it does not tell the client about.
   */
  static Map<Territory, Integer> getOneShipPerLandedUnitLimits(
      final GamePlayer attacker,
      final Collection<Unit> ships,
      final Collection<Territory> targets,
      final Map<Unit, Territory> chosenTargets) {
    final Predicate<Unit> landed = Matches.unitIsOwnedBy(attacker).and(Matches.unitWasAmphibious());
    final List<Territory> bombardedAlready =
        chosenTargets.entrySet().stream()
            .filter(chosen -> !ships.contains(chosen.getKey()))
            .map(Map.Entry::getValue)
            .toList();
    return targets.stream()
        .collect(
            Collectors.toMap(
                Function.identity(),
                target ->
                    target.getUnitCollection().countMatches(landed)
                        - Collections.frequency(bombardedAlready, target)));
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

  int getAssigned(final Territory target, final UnitType type) {
    return assigned.get(target).getInt(type);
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
    return getAssigned(target, type) + Math.min(getUnassigned(type), spareRoom);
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
