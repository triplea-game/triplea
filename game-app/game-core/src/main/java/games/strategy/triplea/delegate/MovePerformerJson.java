package games.strategy.triplea.delegate;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.serializer.SaveFields;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import lombok.experimental.UtilityClass;

/**
 * Turns a move in progress into JSON and back, for {@link AbstractMoveStateSaver}: the steps that
 * it still has to run, those of the AA that fires at it, and what the steps have found out so far.
 */
@UtilityClass
class MovePerformerJson {
  private static final String TYPE = "type";

  /**
   * Writes all but the move itself, which the save has among the other moves.
   *
   * @param ids the ids by which the save knows the moves.
   */
  static void write(
      final MovePerformer performer, final Map<UndoableMove, Integer> ids, final SaveFields out) {
    out.put("currentMove", ids.get(performer.currentMove));
    out.putObjects(
        "airTransports",
        performer.airTransportDependents.entrySet(),
        (entry, entryOut) -> {
          entryOut.putEntity("transport", entry.getKey());
          entryOut.putEntities("units", entry.getValue());
        });
    out.putEntities("arrivingUnits", performer.arrivingUnits);
    out.putObject("aaFire", performer.aaInMoveUtil, MovePerformerJson::writeAaFire);
    ExecutionStackJson.write(performer.executionStack, MovePerformerJson::writeShared, out);
  }

  static MovePerformer read(final SaveFields in, final Map<Integer, UndoableMove> movesById) {
    final MovePerformer performer = new MovePerformer();
    performer.currentMove = UndoableMovesJson.find(in.number("currentMove"), movesById);
    performer.airTransportDependents = new LinkedHashMap<>();
    in.forEach(
        "airTransports",
        entry ->
            performer.airTransportDependents.put(
                entry.entity("transport", Unit.class),
                new LinkedHashSet<>(entry.entities("units", Unit.class))));
    performer.arrivingUnits = in.orNull("arrivingUnits", field -> in.entities(field, Unit.class));
    performer.aaInMoveUtil =
        in.orNull("aaFire", field -> readAaFire(in.fields(field), performer.currentMove));
    ExecutionStackJson.read(
        in, MovePerformerJson::readShared, performer.executionStack, performer::createStep);
    return performer;
  }

  private static void writeAaFire(final AaInMoveUtil aaFire, final SaveFields out) {
    out.putEntities("casualties", aaFire.casualties);
    ExecutionStackJson.write(aaFire.executionStack, MovePerformerJson::writeShared, out);
  }

  private static AaInMoveUtil readAaFire(final SaveFields in, final UndoableMove currentMove) {
    final AaInMoveUtil aaFire = new AaInMoveUtil();
    aaFire.casualties = in.entities("casualties", Unit.class);
    ExecutionStackJson.read(
        in,
        MovePerformerJson::readShared,
        aaFire.executionStack,
        step -> aaFire.createStep(step, currentMove));
    return aaFire;
  }

  /** Saves hold the types, so they never change. */
  private static void writeShared(final Object shared, final SaveFields out) {
    switch (shared) {
      case Territory territory -> {
        out.put(TYPE, "territory");
        out.putEntity("territory", territory);
      }
      case GamePlayer player -> {
        out.put(TYPE, "player");
        out.putEntity("player", player);
      }
      case Route route -> {
        out.put(TYPE, "route");
        out.putEntities("territories", route.getAllTerritories());
      }
      case Collection<?> units -> {
        out.put(TYPE, "units");
        out.putEntities("units", units);
      }
      case Map<?, ?> unitsToTransports -> {
        out.put(TYPE, "transports");
        out.putObjects(
            "loads",
            unitsToTransports.entrySet(),
            (entry, entryOut) -> {
              entryOut.putEntity("unit", entry.getKey());
              entryOut.putEntity("transport", entry.getValue());
            });
      }
      case AtomicReference<?> dice -> {
        out.put(TYPE, "dice");
        out.putObject("dice", (DiceRoll) dice.get(), DiceRollJson::write);
      }
      default -> throw new IllegalArgumentException("Cannot save what steps share: " + shared);
    }
  }

  private static Object readShared(final SaveFields in) {
    final String type = in.string(TYPE);
    return switch (type) {
      case "territory" -> in.entity("territory", Territory.class);
      case "player" -> in.entity("player", GamePlayer.class);
      case "route" -> new Route(in.entities("territories", Territory.class));
      case "units" -> in.entities("units", Unit.class);
      case "transports" -> {
        final Map<Unit, Unit> unitsToTransports = new LinkedHashMap<>();
        in.forEach(
            "loads",
            entry ->
                unitsToTransports.put(
                    entry.entity("unit", Unit.class), entry.entity("transport", Unit.class)));
        yield unitsToTransports;
      }
      case "dice" ->
          new AtomicReference<>(in.orNull("dice", field -> DiceRollJson.read(in.fields(field))));
      default -> throw new IllegalArgumentException("Unknown type of what steps share: " + type);
    };
  }
}
