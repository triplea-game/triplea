package games.strategy.engine.data.serializer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import java.io.Serializable;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.triplea.java.collections.IntegerMap;

/**
 * Shared helpers for {@link TextSaver} implementations: encoding a nested {@link Serializable}
 * sub-state (a delegate's {@code superState} chain, say), and encoding an {@link IntegerMap} keyed
 * by game entities as an array of (reference, value) pairs.
 */
public final class SaverSupport {

  static final String ENCODING = "encoding";
  static final String ENCODING_TEXT = "text";
  static final String ENCODING_NONE = "none";
  static final String TYPE = "type";
  static final String STATE = "state";

  private SaverSupport() {}

  /**
   * Encodes {@code state} as a self-describing record, which {@link #readNested} reads back.
   *
   * @throws IllegalArgumentException if {@link SaverRegistry} has no saver for it.
   */
  public static JsonObject writeNested(
      final @Nullable Serializable state, final GameRefResolver refs) {
    final JsonObject json = new JsonObject();
    if (state == null) {
      json.addProperty(ENCODING, ENCODING_NONE);
      return json;
    }
    final TextSaver<Object> saver =
        SaverRegistry.forInstance(state)
            .orElseThrow(() -> new IllegalArgumentException("No saver for " + state.getClass()));
    json.addProperty(ENCODING, ENCODING_TEXT);
    json.addProperty(TYPE, saver.label());
    json.add(STATE, saver.write(state, refs));
    return json;
  }

  /** Inverse of {@link #writeNested}. */
  public static @Nullable Serializable readNested(
      final JsonObject json, final GameRefResolver refs) {
    final String encoding = json.get(ENCODING).getAsString();
    switch (encoding) {
      case ENCODING_NONE:
        return null;
      case ENCODING_TEXT:
        final String label = json.get(TYPE).getAsString();
        final TextSaver<Object> saver =
            SaverRegistry.forLabel(label)
                .orElseThrow(
                    () -> new IllegalStateException("Save contains an unknown type: " + label));
        return (Serializable)
            saver.read(withMissingFields(json.getAsJsonObject(STATE), saver, refs), refs);
      default:
        throw new IllegalArgumentException("Unknown nested encoding: " + encoding);
    }
  }

  private static JsonObject withMissingFields(
      final JsonObject state, final TextSaver<Object> saver, final GameRefResolver refs) {
    final JsonObject complete = defaultFields(saver, refs);
    complete.keySet().removeIf(field -> !saver.hasDefault(field));
    state.entrySet().forEach(field -> complete.add(field.getKey(), field.getValue()));
    return complete;
  }

  /** What {@code saver} writes for a new object. */
  static <T> JsonObject defaultFields(final TextSaver<T> saver, final GameRefResolver refs) {
    try {
      final Constructor<T> constructor = saver.type().getDeclaredConstructor();
      constructor.setAccessible(true);
      return saver.write(constructor.newInstance(), refs);
    } catch (final ReflectiveOperationException e) {
      throw new IllegalStateException("Cannot create a new " + saver.label(), e);
    }
  }

  /**
   * Encodes an {@link IntegerMap} whose keys are game entities as an array of (ref, value) pairs.
   */
  public static JsonArray writeEntityIntegerMap(
      final @Nullable IntegerMap<?> map, final GameRefResolver refs) {
    final JsonArray array = new JsonArray();
    if (map == null) {
      return array;
    }
    for (final Map.Entry<?, Integer> entry : map.entrySet()) {
      final JsonObject element = new JsonObject();
      element.add("ref", refs.writeRef(entry.getKey()));
      element.addProperty("value", entry.getValue());
      array.add(element);
    }
    return array;
  }

  /** Inverse of {@link #writeEntityIntegerMap}; resolves each ref back to a {@code T}. */
  public static <T> IntegerMap<T> readEntityIntegerMap(
      final JsonArray array, final GameRefResolver refs, final Class<T> valueType) {
    final IntegerMap<T> map = new IntegerMap<>();
    for (final var element : array) {
      final JsonObject object = element.getAsJsonObject();
      final T key = valueType.cast(refs.readRef(object.getAsJsonObject("ref")));
      map.put(key, JsonValues.toInt(object.get("value")));
    }
    return map;
  }

  /** Encodes a collection of game entities as an array of references (by name / UUID). */
  public static JsonArray writeRefList(
      final @Nullable Collection<?> entities, final GameRefResolver refs) {
    final JsonArray array = new JsonArray();
    if (entities != null) {
      for (final Object entity : entities) {
        array.add(refs.writeRef(entity));
      }
    }
    return array;
  }

  /** Inverse of {@link #writeRefList}; resolves each ref back to a {@code T}. */
  public static <T> List<T> readRefList(
      final JsonArray array, final GameRefResolver refs, final Class<T> elementType) {
    final List<T> list = new ArrayList<>();
    for (final var element : array) {
      list.add(elementType.cast(refs.readRef(element.getAsJsonObject())));
    }
    return list;
  }

  /** Encodes a nullable game entity as a reference, or JSON null. */
  public static JsonElement writeRefOrNull(
      final @Nullable Object entity, final GameRefResolver refs) {
    return entity == null ? JsonNull.INSTANCE : refs.writeRef(entity);
  }

  /**
   * Inverse of {@link #writeRefOrNull}; a JSON null (or absent element) resolves to {@code null}.
   */
  public static <T> @Nullable T readRefOrNull(
      final @Nullable JsonElement element, final GameRefResolver refs, final Class<T> type) {
    if (element == null || element.isJsonNull()) {
      return null;
    }
    return type.cast(refs.readRef(element.getAsJsonObject()));
  }
}
