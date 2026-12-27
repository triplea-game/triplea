package games.strategy.engine.history;

import com.google.common.collect.Iterables;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.SaveFields;
import games.strategy.engine.data.serializer.SaveRef.RefKind;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.DiceRollJson;
import games.strategy.triplea.delegate.data.PlacementDescription;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import lombok.experimental.UtilityClass;

/**
 * Writes and reads what the history view shows with an event or its child: {@code
 * {"type":LABEL,..fields}}, or null.
 *
 * <p>The view draws a unit as it is at the point in history that it shows, so an event refers to
 * the game's own units and doesn't hold their state. Type and owner are only for creating a unit
 * that the game doesn't have yet, eg: one that is bought in this event and added by the next
 * change.
 */
@UtilityClass
public class RenderingData {
  private static final String TYPE = "type";
  private static final String TERRITORY = "territory";
  private static final String UNITS = "units";
  private static final String ROUTE = "route";

  /**
   * Returns the JSON for {@code data}.
   *
   * @throws IllegalArgumentException if no event has data of this type.
   */
  public static JsonElement write(final @Nullable Object data, final GameRefResolver refs) {
    final SaveFields out = new SaveFields(refs);
    switch (data) {
      case null -> {
        return JsonNull.INSTANCE;
      }
      case Territory territory -> {
        out.put(TYPE, "territory");
        out.putName(TERRITORY, territory);
      }
      case Unit unit -> {
        out.put(TYPE, "unit");
        writeUnits(List.of(unit), out);
      }
      case Collection<?> units -> {
        out.put(TYPE, "units");
        writeUnits(units, out);
      }
      case MoveDescription move -> {
        checkHasNoTransports(move);
        out.put(TYPE, "move");
        writeUnits(move.getUnits(), out);
        out.putNames(
            ROUTE, move.getRoute().getAllTerritories().stream().map(Territory::getName).toList());
      }
      case PlacementDescription placement -> {
        out.put(TYPE, "placement");
        writeUnits(placement.getUnits(), out);
        out.putName(TERRITORY, placement.getTerritory());
      }
      case DiceRoll roll -> {
        out.put(TYPE, "dice");
        DiceRollJson.write(roll, out);
      }
      default ->
          throw new IllegalArgumentException("Cannot save history details of " + data.getClass());
    }
    return out.json();
  }

  /**
   * Returns the data written by {@link #write}. Units that the game does not have yet are created,
   * so the caller must not hold the read lock of the game, see {@link
   * GameRefResolver#readAddingUnits}.
   *
   * @throws RuntimeException if the JSON has an unknown type, lacks a field, or refers to something
   *     unknown.
   */
  public static @Nullable Object read(final JsonElement json, final GameRefResolver refs) {
    return refs.readAddingUnits(refsWithNewUnits -> readData(json, refsWithNewUnits));
  }

  /**
   * Adds the units that the data names and that the game does not have yet, so that they can be
   * found before the data is read. The caller must not hold the read lock of the game.
   */
  public static void addMissingUnits(final JsonObject json, final GameRefResolver refs) {
    final SaveFields in = new SaveFields(json, refs);
    if (in.has(UNITS)
        && in.objects(UNITS, group -> group.strings("ids")).stream()
            .flatMap(List::stream)
            .anyMatch(id -> !refs.hasUnit(UUID.fromString(id)))) {
      refs.readAddingUnits(refsWithNewUnits -> readUnits(new SaveFields(json, refsWithNewUnits)));
    }
  }

  private static @Nullable Object readData(final JsonElement json, final GameRefResolver refs) {
    if (json.isJsonNull()) {
      return null;
    }
    final SaveFields in = new SaveFields(json.getAsJsonObject(), refs);
    return switch (in.string(TYPE)) {
      case "territory" -> in.entity(RefKind.TERRITORY, TERRITORY);
      case "unit" -> Iterables.getOnlyElement(readUnits(in));
      case "units" -> readUnits(in);
      case "move" -> new MoveDescription(readUnits(in), readRoute(in));
      case "placement" ->
          new PlacementDescription(
              readUnits(in), (Territory) in.entity(RefKind.TERRITORY, TERRITORY));
      case "dice" -> DiceRollJson.read(in);
      default ->
          throw new IllegalArgumentException("Unknown type of history details: " + in.string(TYPE));
    };
  }

  /** Units that follow each other and have the same type and owner share one entry. */
  private static void writeUnits(final Collection<?> units, final SaveFields out) {
    final JsonArray groups = new JsonArray();
    UnitType type = null;
    GamePlayer owner = null;
    JsonArray ids = new JsonArray();
    for (final Object element : units) {
      if (!(element instanceof Unit shownUnit)) {
        throw new IllegalArgumentException("Cannot save history details with " + element);
      }
      // A save from the history still shows units of the game that it was copied from.
      final Unit unit =
          Objects.requireNonNullElse(
              out.refs().getData().getUnits().get(shownUnit.getId()), shownUnit);
      if (!unit.getType().equals(type) || !unit.getOwner().equals(owner)) {
        type = unit.getType();
        owner = unit.getOwner();
        ids = new JsonArray();
        final SaveFields group = new SaveFields(out.refs());
        group.putName("type", type);
        group.putName("owner", owner);
        group.json().add("ids", ids);
        groups.add(group.json());
      }
      ids.add(unit.getId().toString());
    }
    out.json().add(UNITS, groups);
  }

  private static List<Unit> readUnits(final SaveFields in) {
    final List<Unit> units = new ArrayList<>();
    in.forEach(
        UNITS,
        group -> {
          final UnitType type = (UnitType) group.entity(RefKind.UNIT_TYPE, "type");
          final GamePlayer owner = (GamePlayer) group.entity(RefKind.PLAYER, "owner");
          for (final String id : group.strings("ids")) {
            units.add(in.refs().getOrCreateUnit(UUID.fromString(id), type, owner));
          }
        });
    return units;
  }

  /** The moves in a history never have transports, so there is no field for them. */
  private static void checkHasNoTransports(final MoveDescription move) {
    // null in the moves of some old releases
    if (Stream.<Map<?, ?>>of(move.getUnitsToSeaTransports(), move.getAirTransportsDependents())
        .anyMatch(transports -> transports != null && !transports.isEmpty())) {
      throw new IllegalArgumentException("Cannot save the transports of a move: " + move);
    }
  }

  private static Route readRoute(final SaveFields in) {
    return new Route(
        in.names(RefKind.TERRITORY, ROUTE).stream()
            .map(in.refs().getData().getMap()::getTerritoryOrNull)
            .toList());
  }
}
