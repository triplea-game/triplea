package games.strategy.triplea.delegate;

import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.message.wire.EntityRef;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

/**
 * What a player's node needs to know of a move or a placement that was made: enough to list it, to
 * show it on the map, and to check further moves of the same units. The rest of an {@link
 * AbstractUndoableMove}, with which the host undoes it, stays on the host.
 */
public final class MadeMove {
  private final boolean placement;
  private final List<EntityRef> units;

  /** The route of a move, or the producer of a placement and the territory of its units. */
  private final List<EntityRef> territories;

  @Nullable private final List<EntityRef> unloadedTransports;
  @Nullable private final String reasonCantUndo;

  public MadeMove(final AbstractUndoableMove move) {
    this.units = EntityRef.ofUnits(move.getUnits());
    switch (move) {
      case UndoablePlacement madePlacement -> {
        this.placement = true;
        this.territories =
            EntityRef.ofTerritories(
                List.of(madePlacement.getProducerTerritory(), madePlacement.getPlaceTerritory()));
        this.unloadedTransports = null;
        this.reasonCantUndo = null;
      }
      case UndoableMove madeMove -> {
        this.placement = false;
        this.territories = EntityRef.ofTerritories(madeMove.getRoute().getAllTerritories());
        this.unloadedTransports = EntityRef.ofUnits(madeMove.getUnloaded());
        this.reasonCantUndo = madeMove.getCanUndo() ? null : madeMove.getReasonCantUndo();
      }
      default -> throw new IllegalArgumentException("Unknown type of move: " + move.getClass());
    }
  }

  /** Returns the moves, for showing them. Undoing them is up to the host. */
  public static List<AbstractUndoableMove> resolveAll(
      final List<MadeMove> moves, final GameData gameData) {
    final List<AbstractUndoableMove> result = new ArrayList<>();
    for (final MadeMove move : moves) {
      final AbstractUndoableMove resolved = move.resolve(gameData);
      resolved.setIndex(result.size());
      result.add(resolved);
    }
    return result;
  }

  private AbstractUndoableMove resolve(final GameData gameData) {
    final List<Unit> movedUnits = EntityRef.resolveUnits(units, gameData);
    final List<Territory> path = EntityRef.resolveTerritories(territories, gameData);
    if (placement) {
      return new UndoablePlacement(new CompositeChange(), path.get(0), path.get(1), movedUnits);
    }
    final UndoableMove move = new UndoableMove(movedUnits, new Route(path));
    EntityRef.resolveUnits(unloadedTransports, gameData).forEach(move::unload);
    move.setCantUndo(reasonCantUndo);
    return move;
  }
}
