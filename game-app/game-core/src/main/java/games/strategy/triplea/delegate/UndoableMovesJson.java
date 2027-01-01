package games.strategy.triplea.delegate;

import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.changefactory.ChangeSavers;
import games.strategy.engine.data.serializer.SaveFields;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;
import lombok.experimental.UtilityClass;

/**
 * Writes the moves or placements that a player can undo, and reads them back. Each has an id, by
 * which those that depend on it name it, so a long chain of them does not nest.
 *
 * <p>The index of a move and the moves that depend on it are not written: the first is its position
 * in the delegate's list, the second is the reverse of what is written.
 */
@UtilityClass
class UndoableMovesJson {
  private static final String ID = "id";
  private static final String CHANGE = "change";
  private static final String DEPENDENCIES = "dependencies";

  /** The units of a move, which {@code newMove} reads as well. */
  static final String UNITS = "units";

  /**
   * Writes each key of {@code ids}.
   *
   * @param writeFields writes the fields that only this type of move has.
   */
  static <T extends AbstractUndoableMove> void write(
      final String field,
      final Map<T, Integer> ids,
      final BiConsumer<T, SaveFields> writeFields,
      final Function<T, Collection<T>> getDependencies,
      final SaveFields out) {
    out.putObjects(
        field,
        ids.keySet(),
        (move, moveOut) -> {
          writeFields.accept(move, moveOut);
          moveOut.put(ID, ids.get(move));
          moveOut.putEntities(UNITS, move.getUnits());
          moveOut.json().add(CHANGE, ChangeSavers.write(move.change, moveOut.refs()));
          writeIds(DEPENDENCIES, getDependencies.apply(move), ids, moveOut);
        });
  }

  /**
   * Returns the moves by id, in the order in which they were written.
   *
   * @param newMove creates a move from its units and the fields that only this type of move has.
   * @param addDependency makes its first argument depend on the second.
   */
  static <T extends AbstractUndoableMove> Map<Integer, T> read(
      final String field,
      final SaveFields in,
      final Function<SaveFields, T> newMove,
      final BiConsumer<T, T> addDependency) {
    final Map<Integer, T> movesById = new LinkedHashMap<>();
    in.forEach(
        field,
        moveIn -> {
          final T move = newMove.apply(moveIn);
          ((CompositeChange) ChangeSavers.read(moveIn.object(CHANGE), moveIn.refs()))
              .getChanges()
              .forEach(move::addChange);
          movesById.put(moveIn.number(ID), move);
        });
    in.forEach(
        field,
        moveIn -> {
          final T move = movesById.get(moveIn.number(ID));
          readIds(DEPENDENCIES, moveIn, movesById)
              .forEach(dependency -> addDependency.accept(move, dependency));
        });
    return movesById;
  }

  static <T extends AbstractUndoableMove> void writeIds(
      final String field,
      final Collection<T> moves,
      final Map<T, Integer> ids,
      final SaveFields out) {
    out.putNumbers(field, moves.stream().map(move -> getId(move, ids)).toList());
  }

  private static <T extends AbstractUndoableMove> Integer getId(
      final T move, final Map<T, Integer> ids) {
    return Optional.ofNullable(ids.get(move))
        .orElseThrow(() -> new IllegalStateException("Not among the moves to save: " + move));
  }

  /** Returns a list that can be changed. */
  static <T extends AbstractUndoableMove> List<T> readIds(
      final String field, final SaveFields in, final Map<Integer, T> movesById) {
    final List<T> moves = new ArrayList<>();
    in.numbers(field, 0, Integer.MAX_VALUE).forEach(id -> moves.add(find(id, movesById)));
    return moves;
  }

  static <T extends AbstractUndoableMove> T find(final int id, final Map<Integer, T> movesById) {
    return Optional.ofNullable(movesById.get(id))
        .orElseThrow(() -> new IllegalStateException("Save refers to an unknown move: " + id));
  }

  static void restoreIndexes(final List<? extends AbstractUndoableMove> moves) {
    for (int i = 0; i < moves.size(); i++) {
      moves.get(i).setIndex(i);
    }
  }
}
