package games.strategy.engine.data.changefactory;

import games.strategy.engine.data.Change;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitCollection;
import games.strategy.engine.data.UnitHolder;
import games.strategy.engine.data.UnitHolderType;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;

/** Change type that indicates units have been removed from the map. */
@Getter(AccessLevel.PACKAGE)
public class RemoveUnits extends Change {
  private static final long serialVersionUID = -6410444472951010568L;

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

  RemoveUnits(UnitCollection collection, Collection<Unit> units) {
    this(collection.getHolder().getName(), collection.getHolder().getType(), units);
  }

  RemoveUnits(String name, UnitHolderType type, Collection<Unit> units) {
    this(name, type, units, AddUnits.buildUnitOwnerMap(units));
  }

  RemoveUnits(
      String name, UnitHolderType type, Collection<Unit> units, Map<UUID, String> unitOwnerMap) {
    this.name = name;
    this.type = type.id();
    this.units = List.copyOf(units);
    this.unitOwnerMap = unitOwnerMap;
  }

  @Override
  public Change invert() {
    // Note: We pass in unitOwnerMap so that invert() doesn't rely on the current game state.
    return new AddUnits(name, UnitHolderType.fromId(type), units, unitOwnerMap);
  }

  /** A change from before June 2022 doesn't say who owned the units. */
  @Override
  public Change modernize(final GameState data) {
    return unitOwnerMap == null ? new RemoveUnits(name, UnitHolderType.fromId(type), units) : this;
  }

  @Override
  protected void perform(final GameState data) {
    final UnitHolder holder = data.getUnitHolder(name, UnitHolderType.fromId(type));
    holder.getUnitCollection().removeAll(units);
  }

  @Override
  public String toString() {
    return "Remove unit change. Remove from: " + name + " units: " + units;
  }
}
