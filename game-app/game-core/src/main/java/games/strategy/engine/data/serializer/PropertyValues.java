package games.strategy.engine.data.serializer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.ResourceCollection;
import games.strategy.triplea.attachments.UnitAttachment.WhenCombatDamaged;
import games.strategy.triplea.attachments.UnitSupportAttachment.BonusType;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import lombok.experimental.UtilityClass;
import org.triplea.java.collections.IntegerMap;
import org.triplea.util.Triple;
import org.triplea.util.Tuple;

/**
 * Writes and reads the values that properties of units, attachments and games can have, eg: a
 * {@code Map<Territory, IntegerMap<UnitType>>}.
 *
 * <p>Null, strings, booleans and integers are plain JSON. Anything else is {@code
 * {"type":..,"value":..}}, where the type is one of the labels in this class.
 */
@UtilityClass
public class PropertyValues {
  private static final String TYPE = "type";
  private static final String VALUE = "value";
  private static final Set<String> UNORDERED = Set.of("set", "map", "integerMap", "resources");

  /**
   * Returns the JSON for {@code value}.
   *
   * @throws IllegalArgumentException if no property has values of this type.
   */
  public static JsonElement write(final @Nullable Object value, final GameRefResolver refs) {
    return switch (value) {
      case null -> JsonNull.INSTANCE;
      case String string -> new JsonPrimitive(string);
      case Boolean bool -> new JsonPrimitive(bool);
      case Integer integer -> new JsonPrimitive(integer);
      // as a string, so that the scale survives
      case BigDecimal decimal -> typed("decimal", new JsonPrimitive(decimal.toString()));
      case List<?> list -> typed("list", writeAll(list, refs));
      case Set<?> set -> typed("set", writeAll(set, refs));
      case Map<?, ?> map -> typed("map", writeEntries(map.entrySet(), refs));
      case IntegerMap<?> map -> typed("integerMap", writeEntries(map.entrySet(), refs));
      case Tuple<?, ?> tuple ->
          typed("tuple", writeAll(listOf(tuple.getFirst(), tuple.getSecond()), refs));
      case Triple<?, ?, ?> triple ->
          typed(
              "triple",
              writeAll(listOf(triple.getFirst(), triple.getSecond(), triple.getThird()), refs));
      case String[] strings -> typed("stringArray", writeAll(List.of(strings), refs));
      case ResourceCollection resources ->
          typed("resources", writeEntries(resources.getResourcesCopy().entrySet(), refs));
      case BonusType bonus ->
          typed("bonusType", writeAll(List.of(bonus.getName(), bonus.getCount()), refs));
      case WhenCombatDamaged damaged -> typed("whenCombatDamaged", write(damaged.toTuple(), refs));
      default -> typed("ref", refs.writeRef(value));
    };
  }

  /**
   * Returns the value written by {@link #write}. Collections are modifiable, because attachments
   * keep the ones they are given and add to them.
   *
   * @throws RuntimeException if the JSON has an unknown type, or lacks a part.
   */
  public static @Nullable Object read(final JsonElement json, final GameRefResolver refs) {
    if (json.isJsonNull()) {
      return null;
    }
    if (json.isJsonPrimitive()) {
      return readPrimitive(json.getAsJsonPrimitive());
    }
    final String type = JsonValues.toText(json.getAsJsonObject().get(TYPE));
    final JsonElement value = json.getAsJsonObject().get(VALUE);
    return switch (type) {
      case "decimal" -> JsonValues.toDecimal(value);
      case "list" -> readAll(value, refs);
      case "set" -> new LinkedHashSet<>(readAll(value, refs));
      case "map" -> readEntries(value, refs);
      case "integerMap" -> readIntegerMap(value, refs);
      case "tuple" -> {
        final List<Object> parts = readParts(value, 2, refs);
        yield Tuple.of(parts.get(0), parts.get(1));
      }
      case "triple" -> {
        final List<Object> parts = readParts(value, 3, refs);
        yield Triple.of(parts.get(0), parts.get(1), parts.get(2));
      }
      case "stringArray" -> readAll(value, refs).toArray(new String[0]);
      case "resources" -> new ResourceCollection(refs.getData(), readResources(value, refs));
      case "bonusType" -> {
        final List<Object> parts = readParts(value, 2, refs);
        yield new BonusType((String) parts.get(0), (Integer) parts.get(1));
      }
      case "whenCombatDamaged" -> readWhenCombatDamaged(value, refs);
      case "ref" -> refs.readRef(value.getAsJsonObject());
      default -> throw new IllegalArgumentException("Unknown type of property value: " + type);
    };
  }

  /**
   * Returns whether two written values are the same. They can be of different games, as they refer
   * to entities by name. Unlike their text, this doesn't depend on the order in a set or map.
   */
  public static boolean areSame(final JsonElement one, final JsonElement other) {
    return withoutOrder(one).equals(withoutOrder(other));
  }

  private static Object withoutOrder(final JsonElement json) {
    if (json instanceof JsonArray array) {
      return array.asList().stream().map(PropertyValues::withoutOrder).toList();
    }
    if (json instanceof JsonObject typed && typed.has(TYPE)) {
      final String type = typed.get(TYPE).getAsString();
      final Object value = withoutOrder(typed.get(VALUE));
      return List.of(type, UNORDERED.contains(type) ? Set.copyOf((List<?>) value) : value);
    }
    return json;
  }

  private static JsonObject typed(final String type, final JsonElement value) {
    final JsonObject json = new JsonObject();
    json.addProperty(TYPE, type);
    json.add(VALUE, value);
    return json;
  }

  private static JsonArray writeAll(final Collection<?> values, final GameRefResolver refs) {
    final JsonArray array = new JsonArray();
    values.forEach(value -> array.add(write(value, refs)));
    return array;
  }

  private static JsonArray writeEntries(
      final Collection<? extends Map.Entry<?, ?>> entries, final GameRefResolver refs) {
    final JsonArray array = new JsonArray();
    entries.forEach(entry -> array.add(writeAll(listOf(entry.getKey(), entry.getValue()), refs)));
    return array;
  }

  /** Unlike {@link List#of}, allows null. */
  private static List<Object> listOf(final Object... values) {
    return Stream.of(values).toList();
  }

  private static Object readPrimitive(final JsonPrimitive json) {
    if (json.isBoolean()) {
      return json.getAsBoolean();
    }
    return json.isNumber() ? JsonValues.toInt(json) : json.getAsString();
  }

  private static List<Object> readAll(final JsonElement json, final GameRefResolver refs) {
    final List<Object> values = new ArrayList<>();
    json.getAsJsonArray().forEach(element -> values.add(read(element, refs)));
    return values;
  }

  private static List<Object> readParts(
      final JsonElement json, final int count, final GameRefResolver refs) {
    final List<Object> parts = readAll(json, refs);
    if (parts.size() != count) {
      throw new IllegalArgumentException("Expected " + count + " values, but got: " + json);
    }
    return parts;
  }

  private static Map<Object, Object> readEntries(
      final JsonElement json, final GameRefResolver refs) {
    final Map<Object, Object> map = new LinkedHashMap<>();
    for (final JsonElement element : json.getAsJsonArray()) {
      final List<Object> entry = readParts(element, 2, refs);
      map.put(entry.get(0), entry.get(1));
    }
    return map;
  }

  private static IntegerMap<Object> readIntegerMap(
      final JsonElement json, final GameRefResolver refs) {
    final IntegerMap<Object> map = new IntegerMap<>();
    readEntries(json, refs).forEach((key, value) -> map.put(key, (Integer) value));
    return map;
  }

  private static IntegerMap<Resource> readResources(
      final JsonElement json, final GameRefResolver refs) {
    final IntegerMap<Resource> resources = new IntegerMap<>();
    readEntries(json, refs)
        .forEach((resource, count) -> resources.put((Resource) resource, (Integer) count));
    return resources;
  }

  @SuppressWarnings("unchecked")
  private static WhenCombatDamaged readWhenCombatDamaged(
      final JsonElement json, final GameRefResolver refs) {
    return new WhenCombatDamaged(
        (Tuple<Tuple<Integer, Integer>, Tuple<String, String>>) read(json, refs));
  }
}
