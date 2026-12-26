package games.strategy.engine.data.serializer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;
import games.strategy.engine.data.Named;
import games.strategy.engine.data.serializer.SaveRef.RefKind;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.annotation.Nullable;

/**
 * The fields of one change, history node, battle or part of a battle in a save. Reading refuses a
 * missing field, because a change with a guessed value would do something else, and the name or id
 * of an entity that the game does not have.
 */
public record SaveFields(JsonObject json, GameRefResolver refs) {

  public SaveFields(final GameRefResolver refs) {
    this(new JsonObject(), refs);
  }

  public void put(final String field, final @Nullable String value) {
    json.addProperty(field, value);
  }

  public void put(final String field, final int value) {
    json.addProperty(field, value);
  }

  public void put(final String field, final @Nullable Integer value) {
    json.addProperty(field, value);
  }

  /** Writes a decimal as text, see {@link JsonValues#toDecimal}. */
  public void put(final String field, final double value) {
    json.addProperty(field, Double.toString(value));
  }

  public void put(final String field, final boolean value) {
    json.addProperty(field, value);
  }

  public void put(final String field, final @Nullable Enum<?> value) {
    json.addProperty(field, value == null ? null : value.name());
  }

  public void putName(final String field, final Named entity) {
    json.addProperty(field, entity.getName());
  }

  /** Writes names, ids or other texts. */
  public void putNames(final String field, final @Nullable Collection<String> names) {
    putAll(field, names, JsonPrimitive::new);
  }

  public void putNumbers(final String field, final @Nullable Collection<Integer> numbers) {
    putAll(field, numbers, JsonPrimitive::new);
  }

  /** Writes a reference to an entity, see {@link SaveRef}. */
  public void putEntity(final String field, final @Nullable Object entity) {
    json.add(field, SaverSupport.writeRefOrNull(entity, refs));
  }

  /** Writes a reference to each entity, see {@link SaveRef}. */
  public void putEntities(final String field, final @Nullable Collection<?> entities) {
    putAll(field, entities, refs::writeRef);
  }

  /** Writes an object with fields of its own. */
  public <T> void putObject(
      final String field, final @Nullable T value, final BiConsumer<T, SaveFields> writer) {
    json.add(field, value == null ? JsonNull.INSTANCE : writeObject(value, writer));
  }

  /** Writes a list of objects with fields of their own. */
  public <T> void putObjects(
      final String field,
      final @Nullable Collection<T> values,
      final BiConsumer<T, SaveFields> writer) {
    putAll(field, values, value -> writeObject(value, writer));
  }

  private <T> JsonObject writeObject(final T value, final BiConsumer<T, SaveFields> writer) {
    final SaveFields fields = new SaveFields(refs);
    writer.accept(value, fields);
    return fields.json;
  }

  private <T> void putAll(
      final String field,
      final @Nullable Collection<T> values,
      final Function<T, JsonElement> writer) {
    if (values == null) {
      json.add(field, JsonNull.INSTANCE);
      return;
    }
    final JsonArray array = new JsonArray();
    values.forEach(value -> array.add(writer.apply(value)));
    json.add(field, array);
  }

  /** Writes a map from names or ids to numbers or names. */
  public <T> void putMap(
      final String field, final Map<String, T> values, final Function<T, JsonElement> writer) {
    final JsonObject object = new JsonObject();
    values.forEach((key, value) -> object.add(key, writer.apply(value)));
    json.add(field, object);
  }

  /** Writes a property value, see {@link PropertyValues}. */
  public void putValue(final String field, final @Nullable Object value) {
    json.add(field, PropertyValues.write(value, refs));
  }

  public boolean has(final String field) {
    return json.has(field);
  }

  public String string(final String field) {
    return JsonValues.toText(get(field));
  }

  public @Nullable String stringOrNull(final String field) {
    return get(field).isJsonNull() ? null : string(field);
  }

  public int number(final String field) {
    return JsonValues.toInt(get(field));
  }

  /** Reads a number from {@code min} to {@code max}, both included. */
  public int number(final String field, final int min, final int max) {
    return checkRange(number(field), min, max);
  }

  /** Reads a decimal that is neither negative nor beyond the largest double. */
  public double decimal(final String field) {
    final double value = JsonValues.toDecimal(get(field)).doubleValue();
    if (value < 0 || value > Double.MAX_VALUE) {
      throw new JsonParseException("Out of range: " + value);
    }
    return value;
  }

  public boolean flag(final String field) {
    return JsonValues.toFlag(get(field));
  }

  public UUID id(final String field) {
    return UUID.fromString(string(field));
  }

  public <E extends Enum<E>> E constant(final String field, final Class<E> type) {
    return Enum.valueOf(type, string(field));
  }

  /** Reads what {@link #putEntity} wrote. Refuses an entity of another type. */
  public <T> T entity(final String field, final Class<T> type) {
    return toEntity(get(field), type);
  }

  public Object entity(final RefKind kind, final String field) {
    return refs.resolve(new SaveRef(kind, string(field)));
  }

  public String name(final RefKind kind, final String field) {
    return checkKnown(kind, string(field));
  }

  public @Nullable String nameOrNull(final RefKind kind, final String field) {
    return get(field).isJsonNull() ? null : name(kind, field);
  }

  public List<String> names(final RefKind kind, final String field) {
    final List<String> names = new ArrayList<>();
    array(field).forEach(name -> names.add(checkKnown(kind, JsonValues.toText(name))));
    return names;
  }

  public List<String> strings(final String field) {
    return readAll(field, JsonValues::toText);
  }

  /** Reads numbers from {@code min} to {@code max}, both included. */
  public List<Integer> numbers(final String field, final int min, final int max) {
    return readAll(field, number -> checkRange(JsonValues.toInt(number), min, max));
  }

  /** Reads what {@link #putEntities} wrote. Refuses entities of another type. */
  public <T> List<T> entities(final String field, final Class<T> type) {
    return readAll(field, entity -> toEntity(entity, type));
  }

  /** Reads an object with fields of its own. */
  public SaveFields fields(final String field) {
    return new SaveFields(object(field), refs);
  }

  /** Reads a list of objects with fields of their own. */
  public <T> List<T> objects(final String field, final Function<SaveFields, T> reader) {
    return readAll(field, value -> reader.apply(new SaveFields(value.getAsJsonObject(), refs)));
  }

  /** Reads a list of objects with fields of their own, one after the other. */
  public void forEach(final String field, final Consumer<SaveFields> reader) {
    array(field).forEach(value -> reader.accept(new SaveFields(value.getAsJsonObject(), refs)));
  }

  /** Reads a field that may hold null, eg: {@code in.orNull("steps", in::strings)}. */
  public <T> @Nullable T orNull(final String field, final Function<String, T> reader) {
    return get(field).isJsonNull() ? null : reader.apply(field);
  }

  /** Reads a map from unit ids to numbers. */
  public Map<String, Integer> numbersByUnit(final String field) {
    final Map<String, Integer> numbers = new LinkedHashMap<>();
    forEachUnit(field, (unitId, number) -> numbers.put(unitId, JsonValues.toInt(number)));
    return numbers;
  }

  /** Reads a map from unit ids to player names. */
  public Map<String, String> playersByUnit(final String field) {
    final Map<String, String> players = new LinkedHashMap<>();
    forEachUnit(
        field,
        (unitId, player) ->
            players.put(unitId, checkKnown(RefKind.PLAYER, JsonValues.toText(player))));
    return players;
  }

  public @Nullable Object value(final String field) {
    return PropertyValues.read(get(field), refs);
  }

  public JsonArray array(final String field) {
    return get(field).getAsJsonArray();
  }

  public JsonObject object(final String field) {
    return get(field).getAsJsonObject();
  }

  public JsonElement get(final String field) {
    final JsonElement value = json.get(field);
    if (value == null) {
      throw new JsonParseException("No '" + field + "' in: " + json);
    }
    return value;
  }

  private void forEachUnit(final String field, final BiConsumer<String, JsonElement> action) {
    object(field)
        .asMap()
        .forEach((unitId, value) -> action.accept(checkKnown(RefKind.UNIT, unitId), value));
  }

  /** Returns a list that can be changed. */
  private <T> List<T> readAll(final String field, final Function<JsonElement, T> reader) {
    final List<T> values = new ArrayList<>();
    array(field).forEach(value -> values.add(reader.apply(value)));
    return values;
  }

  private <T> T toEntity(final JsonElement reference, final Class<T> type) {
    return type.cast(refs.readRef(reference.getAsJsonObject()));
  }

  private static int checkRange(final int number, final int min, final int max) {
    if (number < min || number > max) {
      throw new JsonParseException(
          String.format("Out of range: %d, expected %d to %d", number, min, max));
    }
    return number;
  }

  private String checkKnown(final RefKind kind, final String name) {
    refs.resolve(new SaveRef(kind, name));
    return name;
  }
}
