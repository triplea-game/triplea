package games.strategy.triplea.planner;

import static java.util.function.Predicate.not;

import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.UnitComparator;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import lombok.experimental.UtilityClass;

/** Chooses units for a planned move. */
@UtilityClass
class UnitPicker {
  /**
   * Adds units of a stack to the picked ones. Units without a plan come first, because a new move
   * replaces what was planned for a unit.
   */
  static Set<Unit> pickMore(
      final Collection<Unit> picked,
      final Collection<Unit> stack,
      final Set<UUID> plannedUnits,
      final int maxCount) {
    final Set<Unit> result = new LinkedHashSet<>(picked);
    stack.stream()
        .filter(not(picked::contains))
        .sorted(
            Comparator.<Unit, Boolean>comparing(unit -> plannedUnits.contains(unit.getId()))
                .thenComparing(UnitComparator.getHighestToLowestMovementComparator()))
        .limit(maxCount)
        .forEach(result::add);
    return result;
  }
}
