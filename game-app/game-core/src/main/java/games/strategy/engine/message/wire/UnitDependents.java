package games.strategy.engine.message.wire;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Unit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;

/** A unit with the units that depend on it, eg: a transport with its cargo. */
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public final class UnitDependents {
  private final EntityRef unit;
  @Nullable private final List<EntityRef> dependents;

  /** Returns null for null, like {@link #resolve}. */
  public static @Nullable List<UnitDependents> of(
      final @Nullable Map<Unit, ? extends Collection<Unit>> dependents) {
    if (dependents == null) {
      return null;
    }
    final List<UnitDependents> result = new ArrayList<>(dependents.size());
    dependents.forEach(
        (unit, units) ->
            result.add(new UnitDependents(EntityRef.of(unit), EntityRef.ofUnits(units))));
    return result;
  }

  public static @Nullable Map<Unit, Collection<Unit>> resolve(
      final @Nullable List<UnitDependents> dependents, final GameData gameData) {
    if (dependents == null) {
      return null;
    }
    final Map<Unit, Collection<Unit>> result = new HashMap<>();
    dependents.forEach(
        entry ->
            result.put(
                entry.unit.resolveUnit(gameData),
                EntityRef.resolveUnits(entry.dependents, gameData)));
    return result;
  }
}
