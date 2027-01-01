package games.strategy.engine.data;

import games.strategy.engine.history.History;
import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.experimental.UtilityClass;

/** Takes the game of a save back to its start. */
@UtilityClass
class GameRewinder {
  @SuppressWarnings("unchecked")
  static List<Change> getChanges(final GameData data) throws ReflectiveOperationException {
    final Field changes = History.class.getDeclaredField("changes");
    changes.setAccessible(true);
    return (List<Change>) changes.get(data.getHistory());
  }

  static void undoAll(final GameData data) throws ReflectiveOperationException {
    getChanges(data).reversed().forEach(change -> data.performChange(change.invert()));
  }

  /** Leaves the game with the units that a game has at its start, before any change adds more. */
  @SuppressWarnings("unchecked")
  static void forgetUnitsNotInPlay(final GameData data) throws ReflectiveOperationException {
    final Set<Unit> unitsInPlay = new HashSet<>();
    data.getMap().getTerritories().forEach(t -> unitsInPlay.addAll(t.getUnits()));
    data.getPlayerList().getPlayers().forEach(p -> unitsInPlay.addAll(p.getUnits()));
    final Field allUnits = UnitsList.class.getDeclaredField("allUnits");
    allUnits.setAccessible(true);
    ((Map<UUID, Unit>) allUnits.get(data.getUnits())).values().retainAll(unitsInPlay);
  }
}
