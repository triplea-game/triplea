package games.strategy.triplea.delegate;

import com.google.gson.JsonObject;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.SaveFields;
import games.strategy.engine.data.serializer.SaverSupport;
import games.strategy.engine.data.serializer.TextSaver;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Text serializer for {@code AbstractMoveExtendedDelegateState}, the state that all move delegates
 * share: the moves that can be undone, and a move that is in progress because the game was saved
 * while a player had to answer a question about it, eg: which units the AA guns hit.
 *
 * <p>The move in progress is among the other moves, and what {@link MovePerformerJson} writes
 * refers to it by its id.
 */
public final class AbstractMoveStateSaver implements TextSaver<AbstractMoveExtendedDelegateState> {
  private static final String MOVE_IN_PROGRESS = "tempMovePerformer";

  @Override
  public Class<AbstractMoveExtendedDelegateState> type() {
    return AbstractMoveExtendedDelegateState.class;
  }

  @Override
  public JsonObject write(final AbstractMoveExtendedDelegateState s, final GameRefResolver refs) {
    final Map<UndoableMove, Integer> ids = assignIds(s);
    final SaveFields out = new SaveFields(refs);
    out.json().add("superState", SaverSupport.writeNested(s.superState, refs));
    UndoableMovesJson.write(
        "moves", ids, AbstractMoveStateSaver::writeFields, UndoableMove::getDependencies, out);
    UndoableMovesJson.writeIds("movesToUndo", s.movesToUndo, ids, out);
    out.putObject(
        MOVE_IN_PROGRESS,
        s.tempMovePerformer,
        (performer, performerOut) -> MovePerformerJson.write(performer, ids, performerOut));
    return out.json();
  }

  /** Without the move in progress, its units would be back at its start, and no AA have fired. */
  @Override
  public boolean hasDefault(final String field) {
    return !MOVE_IN_PROGRESS.equals(field);
  }

  @Override
  public AbstractMoveExtendedDelegateState read(final JsonObject json, final GameRefResolver refs) {
    final SaveFields in = new SaveFields(json, refs);
    final AbstractMoveExtendedDelegateState s = new AbstractMoveExtendedDelegateState();
    s.superState = SaverSupport.readNested(in.object("superState"), refs);
    final Map<Integer, UndoableMove> movesById =
        UndoableMovesJson.read(
            "moves", in, AbstractMoveStateSaver::readMove, UndoableMove::addDependency);
    s.movesToUndo = UndoableMovesJson.readIds("movesToUndo", in, movesById);
    UndoableMovesJson.restoreIndexes(s.movesToUndo);
    s.tempMovePerformer =
        in.orNull(MOVE_IN_PROGRESS, field -> MovePerformerJson.read(in.fields(field), movesById));
    return s;
  }

  /**
   * Covers every move that can be reached, not only those in the list: the move in progress is not
   * in it yet, and a move that failed halfway never gets there but still blocks those it depends
   * on.
   */
  private static Map<UndoableMove, Integer> assignIds(final AbstractMoveExtendedDelegateState s) {
    final Deque<UndoableMove> open = new ArrayDeque<>(s.movesToUndo);
    if (s.tempMovePerformer != null && s.tempMovePerformer.getCurrentMove() != null) {
      open.add(s.tempMovePerformer.getCurrentMove());
    }
    final Map<UndoableMove, Integer> ids = new LinkedHashMap<>();
    while (!open.isEmpty()) {
      final UndoableMove move = open.remove();
      if (ids.putIfAbsent(move, ids.size()) == null) {
        open.addAll(move.getDependencies());
        open.addAll(move.getDependents());
      }
    }
    return ids;
  }

  private static void writeFields(final UndoableMove move, final SaveFields out) {
    out.putEntities("route", move.getRoute().getAllTerritories());
    out.put("description", move.getDescription());
    out.put("reasonCantUndo", move.getOwnReasonCantUndo());
    out.putEntities("conquered", move.getConquered());
    out.putEntities("loaded", move.getLoaded());
    out.putEntities("unloaded", move.getUnloaded());
  }

  private static UndoableMove readMove(final SaveFields in) {
    final UndoableMove move =
        new UndoableMove(
            in.entities(UndoableMovesJson.UNITS, Unit.class),
            new Route(in.entities("route", Territory.class)));
    move.setDescription(in.stringOrNull("description"));
    move.setCantUndo(in.stringOrNull("reasonCantUndo"));
    in.entities("conquered", Territory.class).forEach(move::addToConquered);
    in.entities("loaded", Unit.class).forEach(move::load);
    in.entities("unloaded", Unit.class).forEach(move::unload);
    return move;
  }
}
