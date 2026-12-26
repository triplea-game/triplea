package games.strategy.engine.data.serializer;

import com.google.common.collect.Maps;
import com.google.common.collect.Multimap;
import com.google.common.hash.HashFunction;
import com.google.common.hash.Hashing;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.IAttachment;
import games.strategy.engine.data.Named;
import games.strategy.engine.data.Unit;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.annotation.Nullable;

/**
 * Hashes a game: one hash for each field of each class, over all objects that the game refers to.
 * If two games have different hashes for a field, it has another value somewhere.
 *
 * <p>The hashes are the same in every run and on every computer. So nothing here may depend on
 * {@code hashCode}, or on the order of a set or a map. Unlike for {@link ObjectGraphDiff}, a list
 * of units or texts has no order either, and an empty collection is the same as none, because such
 * a difference means nothing to the player.
 */
public final class ObjectGraphHashes {
  /** Unlike most fast hash functions, this one is guaranteed to stay the same. */
  private static final HashFunction FINGERPRINT = Hashing.farmHashFingerprint64();

  /** Short, because a save has hundreds of hashes. One change in 16 million goes unnoticed. */
  private static final int HEX_DIGITS = 6;

  private final Set<String> ignoredFields;

  /** For each field the sum of the hashes of its values, as that doesn't depend on their order. */
  private final Map<String, Long> sums = new TreeMap<>();

  private final Set<Object> found = Collections.newSetFromMap(new IdentityHashMap<>());
  private final Deque<Object> open = new ArrayDeque<>();

  private ObjectGraphHashes(final Set<String> ignoredFields) {
    this.ignoredFields = ignoredFields;
  }

  /**
   * Returns the hash for each field.
   *
   * @param ignoredFields names of fields to leave out, as {@code SimpleClassName.fieldName}, which
   *     is also how the returned map names them
   */
  public static Map<String, String> of(final GameData data, final Set<String> ignoredFields) {
    final ObjectGraphHashes hashes = new ObjectGraphHashes(ignoredFields);
    hashes.addFields(data, "");
    while (!hashes.open.isEmpty()) {
      final Object entity = hashes.open.remove();
      hashes.addFields(entity, getId(entity));
    }
    return Maps.transformValues(hashes.sums, sum -> HexFormat.of().toHexDigits(sum, HEX_DIGITS));
  }

  /**
   * Adds the fields of {@code object}. The {@code path} tells it apart from others of its class.
   */
  private void addFields(final Object object, final String path) {
    for (final Field field : ObjectGraphDiff.getFields(object.getClass())) {
      final String name = getName(field);
      // an inner class refers to the object around it, which has these fields already
      if (!ignoredFields.contains(name) && !field.isSynthetic()) {
        final String value = toText(getValue(field, object), path);
        sums.merge(name, hash(path + "=" + value), Long::sum);
      }
    }
  }

  private static String getName(final Field field) {
    return field.getDeclaringClass().getSimpleName() + "." + field.getName();
  }

  private static @Nullable Object getValue(final Field field, final Object object) {
    try {
      return field.get(object);
    } catch (final IllegalAccessException e) {
      throw new IllegalStateException(e);
    }
  }

  private static long hash(final String text) {
    return FINGERPRINT.hashString(text, StandardCharsets.UTF_8).asLong();
  }

  /**
   * Returns a text for {@code value}. For an entity that is its id, and its fields are added later.
   * The fields of any other object of the game are added right away.
   */
  private String toText(final @Nullable Object value, final String path) {
    return switch (value) {
      case null -> "";
      // almost everything refers to its game
      case GameData _ -> "";
      case Class<?> type -> type.getSimpleName();
      case Enum<?> constant -> constant.name();
      case Object simple when ObjectGraphDiff.isValue(simple) -> simple.toString();
      case Object entity when isEntity(entity) -> {
        if (found.add(entity)) {
          open.add(entity);
        }
        yield getId(entity);
      }
      case Map<?, ?> map ->
          joinSorted(
              map.entrySet().stream()
                  .map(
                      entry -> {
                        final String key = toKey(entry.getKey(), path);
                        return key + "=" + toText(entry.getValue(), path + "/" + key);
                      }));
      case Multimap<?, ?> map -> toText(Maps.transformValues(map.asMap(), HashSet::new), path);
      case Set<?> set -> joinSorted(set.stream().map(element -> toText(element, path)));
      case Collection<?> list -> {
        final List<String> texts = new ArrayList<>();
        list.forEach(element -> texts.add(toText(element, path + "/" + texts.size())));
        yield joinSorted(texts.stream());
      }
      default -> {
        if (value.getClass().isArray()) {
          yield toText(ObjectGraphDiff.toList(value), path);
        }
        if (value.getClass().getName().startsWith("games.strategy.")) {
          addFields(value, path);
          yield "object";
        }
        // a tuple or the like, so its fields say nothing without the one that holds it
        yield joinSorted(
            ObjectGraphDiff.getFields(value.getClass()).stream()
                .map(field -> field.getName() + "=" + toText(getValue(field, value), path)));
      }
    };
  }

  /** A pair of players is a key as well, and equal to one the other way round. */
  private String toKey(final Object key, final String path) {
    if (ObjectGraphDiff.isValue(key) || isEntity(key)) {
      return toText(key, path);
    }
    return joinSorted(
        ObjectGraphDiff.getFields(key.getClass()).stream()
            .map(field -> toText(getValue(field, key), path)));
  }

  private static String joinSorted(final Stream<String> texts) {
    return texts.sorted().collect(Collectors.joining(","));
  }

  private static boolean isEntity(final Object object) {
    return object instanceof Unit || object instanceof IAttachment || object instanceof Named;
  }

  private static String getId(final Object entity) {
    return switch (entity) {
      case Unit unit -> unit.getId().toString();
      case IAttachment attachment ->
          attachment.getName() + " of " + getId(attachment.getAttachedTo());
      case Named named -> named.getName();
      default -> throw new IllegalArgumentException("Not an entity: " + entity);
    };
  }
}
