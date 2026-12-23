package games.strategy.engine.data.serializer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.io.Serializable;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.annotation.Nullable;
import org.triplea.java.collections.IntegerMap;

/**
 * Shared helpers for {@link TextSaver} implementations: encoding a nested {@link Serializable}
 * sub-state (a delegate's {@code superState} chain, say) as text when a saver exists for it and as
 * a Java-serialized blob otherwise, and encoding an {@link IntegerMap} keyed by game entities as an
 * array of (reference, value) pairs.
 */
public final class SaverSupport {

  static final String ENCODING = "encoding";
  static final String ENCODING_TEXT = "text";
  static final String ENCODING_JAVA = "java";
  static final String ENCODING_NONE = "none";
  static final String STATE_CLASS = "stateClass";
  static final String STATE = "state";
  static final String BYTES = "bytes";

  private SaverSupport() {}

  /**
   * Encodes {@code state} as a self-describing record: natively via its registered {@link
   * TextSaver} when one exists, otherwise as a base64 legacy blob (or {@code none} for null). Read
   * back with {@link #readNested}.
   */
  public static JsonObject writeNested(
      final @Nullable Serializable state, final GameRefResolver refs) {
    final JsonObject json = new JsonObject();
    if (state == null) {
      json.addProperty(ENCODING, ENCODING_NONE);
      return json;
    }
    final Optional<TextSaver<Object>> saver = SaverRegistry.forInstance(state);
    if (saver.isPresent()) {
      json.addProperty(ENCODING, ENCODING_TEXT);
      json.addProperty(STATE_CLASS, state.getClass().getName());
      json.add(STATE, saver.get().write(state, refs));
    } else {
      json.addProperty(ENCODING, ENCODING_JAVA);
      json.addProperty(BYTES, toBlob(state, refs));
    }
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
        final Class<?> stateClass = loadClass(json.get(STATE_CLASS).getAsString());
        @SuppressWarnings("unchecked")
        final TextSaver<Object> saver =
            (TextSaver<Object>)
                SaverRegistry.forType(stateClass)
                    .orElseThrow(
                        () ->
                            new IllegalStateException(
                                "No TextSaver for nested state " + stateClass.getName()));
        return (Serializable) saver.read(json.getAsJsonObject(STATE), refs);
      case ENCODING_JAVA:
        return (Serializable) fromBlob(json.get(BYTES).getAsString(), refs);
      default:
        throw new IllegalArgumentException("Unknown nested encoding: " + encoding);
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
      map.put(key, object.get("value").getAsInt());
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

  static String toBlob(final Serializable value, final GameRefResolver refs) {
    try {
      final ByteArrayOutputStream bos = new ByteArrayOutputStream();
      try (ObjectOutputStream out = new RefObjectOutputStream(bos, refs)) {
        out.writeObject(value);
      }
      return Base64.getEncoder().encodeToString(bos.toByteArray());
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static Object fromBlob(final String base64, final GameRefResolver refs) {
    final byte[] bytes = Base64.getDecoder().decode(base64);
    try (ObjectInputStream in = new RefObjectInputStream(new ByteArrayInputStream(bytes), refs)) {
      return in.readObject();
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    } catch (final ClassNotFoundException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Stands in for a game entity inside a blob; holds the JSON of its {@link SaveRef}. */
  private record BlobRef(String json) implements Serializable {}

  /**
   * Writes game entities as {@link BlobRef}s. Without this every blob would hold its own copy of
   * the whole {@code GameData}, and the reloaded delegate would act on units and territories that
   * are not the ones in the game.
   */
  private static final class RefObjectOutputStream extends ObjectOutputStream {
    private final GameRefResolver refs;

    RefObjectOutputStream(final OutputStream out, final GameRefResolver refs) throws IOException {
      super(out);
      this.refs = refs;
      enableReplaceObject(true);
    }

    @Override
    protected Object replaceObject(final Object value) {
      return refs.findIdentityRef(value)
          .<Object>map(ref -> new BlobRef(ref.toJson().toString()))
          .orElse(value);
    }
  }

  private static final class RefObjectInputStream extends ObjectInputStream {
    private final GameRefResolver refs;

    RefObjectInputStream(final InputStream in, final GameRefResolver refs) throws IOException {
      super(in);
      this.refs = refs;
      enableResolveObject(true);
    }

    @Override
    protected Object resolveObject(final Object value) {
      return value instanceof BlobRef ref
          ? refs.readRef(JsonParser.parseString(ref.json()).getAsJsonObject())
          : value;
    }
  }

  private static Class<?> loadClass(final String name) {
    try {
      return Class.forName(name);
    } catch (final ClassNotFoundException e) {
      throw new IllegalStateException(e);
    }
  }
}
