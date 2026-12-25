package games.strategy.engine.data.changefactory;

import games.strategy.engine.data.Change;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitCollection;
import games.strategy.engine.data.UnitHolder;
import games.strategy.engine.data.UnitHolderType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.Getter;

/** Add units. */
@Getter(AccessLevel.PACKAGE)
public class AddUnits extends Change {
  private static final long serialVersionUID = 2694342784633196289L;

  private final String name;
  private final Collection<Unit> units;

  /** A {@link UnitHolderType} id, because older clients and save games hold a string here. */
  private final String type;

  /**
   * The unit's owner can be modified sometime after this Change is created but before it is
   * performed. To ensure that the newly created units have the correct ownership, their original
   * owners are stored in this separate map.
   */
  private final Map<UUID, String> unitOwnerMap;

  AddUnits(UnitCollection collection, Collection<Unit> units) {
    this(collection.getHolder().getName(), collection.getHolder().getType(), units);
  }

  AddUnits(String name, UnitHolderType type, Collection<Unit> units) {
    this(name, type, units, AddUnits.buildUnitOwnerMap(units));
  }

  AddUnits(
      String name, UnitHolderType type, Collection<Unit> units, Map<UUID, String> unitOwnerMap) {
    this.name = name;
    this.type = type.id();
    this.units = List.copyOf(units);
    this.unitOwnerMap = unitOwnerMap;
  }

  /** Returns an unmodifiable map of unit UUIDs to player names. */
  public static Map<UUID, String> buildUnitOwnerMap(final Collection<Unit> units) {
    // Tolerate duplicate UUIDs: if a unit appears more than once (e.g. a corrupted save where
    // two Unit objects share an id), keep the first owner. Without a merge function, toMap
    // throws IllegalStateException and blocks edit-mode removal of the offending units.
    return units.stream()
        .collect(
            Collectors.toMap(
                Unit::getId,
                u -> u.getOwner().getName(),
                (existing, duplicate) -> existing,
                // Units join a territory in this order, which must be the same on each computer
                LinkedHashMap::new));
  }

  @Override
  public Change invert() {
    // Note: We pass in unitOwnerMap so that invert() doesn't rely on the current game state.
    return new RemoveUnits(name, UnitHolderType.fromId(type), units, unitOwnerMap);
  }

  /** A change from before June 2022 doesn't say who owned the units. */
  @Override
  public Change modernize(final GameState data) {
    return unitOwnerMap == null ? new AddUnits(name, UnitHolderType.fromId(type), units) : this;
  }

  @Override
  protected void perform(final GameState data) {
    final UnitHolder holder = data.getUnitHolder(name, UnitHolderType.fromId(type));
    final Collection<Unit> unitsWithCorrectOwner =
        // old saved games will have a null unitOwnerMap
        unitOwnerMap == null ? units : buildUnitsWithOwner(data);
    holder.getUnitCollection().addAll(unitsWithCorrectOwner);
  }

  private Collection<Unit> buildUnitsWithOwner(final GameState data) {
    final List<Unit> unitsWithOwner = new ArrayList<>();
    // The order of the units, not that of the map, so that replaying the change gives the same
    // game.
    for (final Unit addedUnit : units) {
      final Unit unit =
          Optional.ofNullable(data.getUnits().get(addedUnit.getId())).orElse(addedUnit);
      final String owner = unitOwnerMap.get(addedUnit.getId());
      if (owner != null) {
        unit.setOwner(data.getPlayerList().getPlayerId(owner));
      }
      unitsWithOwner.add(unit);
    }
    return unitsWithOwner;
  }

  @Override
  public String toString() {
    return "Add unit change.  Add to: " + name + " units: " + units;
  }
}
