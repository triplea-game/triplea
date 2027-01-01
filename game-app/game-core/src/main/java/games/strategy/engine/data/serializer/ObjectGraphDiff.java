package games.strategy.engine.data.serializer;

import com.google.common.collect.Multimap;
import com.google.common.primitives.Primitives;
import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.history.History;
import games.strategy.triplea.delegate.data.BattleRecords;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import javax.annotation.Nullable;
import org.triplea.java.collections.IntegerMap;

/**
 * Compares two objects, and everything they refer to, field by field. Unlike a comparison of what a
 * {@link TextSaver} writes, it notices a field that the saver forgot; unlike {@code equals}, it
 * looks beyond the name or id of units, territories and the like.
 *
 * <p>Sets and maps are equal whatever their order and implementation. A set can also hold objects
 * without an {@code equals}, eg: moves, if a list holds them as well. Composite changes are equal
 * whatever their nesting, which has no effect. Transient fields are caches or listeners, so they
 * don't count.
 */
public final class ObjectGraphDiff {
  private static final int MAX_DIFFERENCES = 20;
  private static final Map<Class<?>, List<Field>> FIELDS_BY_CLASS = new ConcurrentHashMap<>();

  private final Set<String> ignoredFields;
  private final boolean ignoresEmpty;
  private final Set<IdentityPair> seen = new HashSet<>();

  /** For each expected object, the actual one that was found first in the same place. */
  private final Map<Object, Object> counterparts = new IdentityHashMap<>();

  private final Deque<Pair> open = new ArrayDeque<>();
  private final List<String> differences = new ArrayList<>();

  private ObjectGraphDiff(final Set<String> ignoredFields, final boolean ignoresEmpty) {
    this.ignoredFields = ignoredFields;
    this.ignoresEmpty = ignoresEmpty;
  }

  /**
   * Returns a line for each difference, up to a limit; empty if the objects are equal.
   *
   * @param ignoredFields names of fields to leave out, as {@code SimpleClassName.fieldName}
   */
  public static List<String> between(
      final Object expected, final Object actual, final String... ignoredFields) {
    return new ObjectGraphDiff(Set.of(ignoredFields), false).compareAll(expected, actual);
  }

  /**
   * Like {@link #between}, but takes null for the same as an empty collection or map, and a missing
   * map entry for the same as an empty one. In an {@link IntegerMap}, a missing entry is the same
   * as 0; in any other map it is not, eg: a game option of 0 differs from one that is not set.
   */
  public static List<String> betweenIgnoringEmpty(
      final Object expected, final Object actual, final String... ignoredFields) {
    return new ObjectGraphDiff(Set.of(ignoredFields), true).compareAll(expected, actual);
  }

  private List<String> compareAll(final Object expected, final Object actual) {
    open.add(new Pair("", expected, actual));
    while (!open.isEmpty() && differences.size() < MAX_DIFFERENCES) {
      compare(open.remove());
    }
    return differences;
  }

  private record Pair(String path, Object expected, Object actual) {}

  private record IdentityPair(Object expected, Object actual) {
    @Override
    public boolean equals(final Object o) {
      return o instanceof IdentityPair other
          && expected == other.expected
          && actual == other.actual;
    }

    @Override
    public int hashCode() {
      return 31 * System.identityHashCode(expected) + System.identityHashCode(actual);
    }
  }

  private void compare(final Pair pair) {
    final Object expected = pair.expected;
    final Object actual = pair.actual;
    if (expected == actual || (expected != null && isValue(expected))) {
      if (!Objects.equals(expected, actual)) {
        report(pair, expected + " != " + actual);
      }
      return;
    }
    if (expected == null || actual == null) {
      if (!ignoresEmpty || !isEmpty(expected) || !isEmpty(actual)) {
        report(pair, expected + " != " + actual);
      }
      return;
    }
    if (!seen.add(new IdentityPair(expected, actual))) {
      return;
    }
    counterparts.putIfAbsent(expected, actual);
    switch (expected) {
      case Map<?, ?> map when actual instanceof Map<?, ?> other -> compareMaps(pair, map, other);
      // a set has no order, even if the other object is a list
      case Set<?> set when actual instanceof Collection<?> other && set.size() == other.size() ->
          compareMaps(pair, byCounterpart(set), byItself(other));
      case Multimap<?, ?> map when actual instanceof Multimap<?, ?> other ->
          compareMaps(pair, toMapOfSets(map), toMapOfSets(other));
      case IntegerMap<?> map when ignoresEmpty && actual instanceof IntegerMap<?> other ->
          compareMaps(pair, withoutZeros(map), withoutZeros(other));
      // it has another class in old saves
      case GamePlayer player when player.isNull() && actual instanceof GamePlayer other ->
          open.add(new Pair(pair.path + ".isNull", true, other.isNull()));
      // the fields of its superclass are out of reach
      case History history when actual instanceof History other ->
          compareLists(pair, history.getRecords(), other.getRecords());
      case Collection<?> list when actual instanceof Collection<?> other ->
          compareLists(pair, new ArrayList<>(list), new ArrayList<>(other));
      case AtomicReference<?> reference when actual instanceof AtomicReference<?> other ->
          open.add(new Pair(pair.path, reference.get(), other.get()));
      case CompositeChange change when actual instanceof CompositeChange other ->
          compareLists(pair, change.flatten().getChanges(), other.flatten().getChanges());
      default -> {
        if (expected.getClass() != actual.getClass()) {
          report(pair, expected.getClass() + " != " + actual.getClass());
        } else if (expected.getClass().isArray()) {
          compareLists(pair, toList(expected), toList(actual));
        } else {
          compareFields(pair);
        }
      }
    }
  }

  private static boolean isEmpty(final @Nullable Object object) {
    return switch (object) {
      case null -> true;
      case Collection<?> collection -> collection.isEmpty();
      case Map<?, ?> map -> map.isEmpty();
      case Multimap<?, ?> map -> map.isEmpty();
      case IntegerMap<?> map -> map.allValuesEqual(0);
      case BattleRecords records -> BattleRecords.getAllRecords(records).isEmpty();
      default -> false;
    };
  }

  static boolean isValue(final Object object) {
    return object instanceof String
        || object instanceof Enum<?>
        || object instanceof UUID
        || object instanceof BigDecimal
        || object instanceof Class<?>
        || Primitives.isWrapperType(object.getClass());
  }

  private static Map<Object, Object> byItself(final Collection<?> values) {
    final Map<Object, Object> map = new HashMap<>();
    values.forEach(element -> map.put(element, element));
    return map;
  }

  private Map<Object, Object> byCounterpart(final Set<?> set) {
    final Map<Object, Object> map = new HashMap<>();
    set.forEach(element -> map.put(counterparts.getOrDefault(element, element), element));
    return map;
  }

  /**
   * A multimap can have another class, with lists instead of sets, once it was saved and loaded.
   */
  private static Map<Object, Object> toMapOfSets(final Multimap<?, ?> multimap) {
    final Map<Object, Object> map = new HashMap<>();
    multimap.asMap().forEach((key, values) -> map.put(key, new HashSet<>(values)));
    return map;
  }

  private static Map<Object, Object> withoutZeros(final IntegerMap<?> numbers) {
    final Map<Object, Object> map = new HashMap<>();
    numbers.entrySet().stream()
        .filter(entry -> entry.getValue() != 0)
        .forEach(entry -> map.put(entry.getKey(), entry.getValue()));
    return map;
  }

  static List<Object> toList(final Object array) {
    final List<Object> list = new ArrayList<>();
    for (int i = 0; i < Array.getLength(array); i++) {
      list.add(Array.get(array, i));
    }
    return list;
  }

  private void compareMaps(final Pair pair, final Map<?, ?> expected, final Map<?, ?> actual) {
    // a copy, because a map filled while its keys were half read cannot find them
    final Map<Object, Object> actualByKey = new HashMap<>(actual);
    for (final Map.Entry<?, ?> entry : expected.entrySet()) {
      final String path = pair.path + "[" + entry.getKey() + "]";
      if (!actualByKey.containsKey(entry.getKey())) {
        if (!isIgnoredEntry(entry.getValue())) {
          report(pair, "lacks " + entry.getKey());
        }
      } else {
        open.add(new Pair(path, entry.getValue(), actualByKey.remove(entry.getKey())));
      }
    }
    actualByKey.values().removeIf(this::isIgnoredEntry);
    if (!actualByKey.isEmpty()) {
      report(pair, "has unexpected " + actualByKey.keySet());
    }
  }

  private boolean isIgnoredEntry(final @Nullable Object value) {
    return ignoresEmpty && isEmpty(value);
  }

  private void compareLists(final Pair pair, final List<?> expected, final List<?> actual) {
    if (expected.size() != actual.size()) {
      report(pair, expected.size() + " elements != " + actual.size() + " elements");
      return;
    }
    for (int i = 0; i < expected.size(); i++) {
      open.add(new Pair(pair.path + "[" + i + "]", expected.get(i), actual.get(i)));
    }
  }

  private void compareFields(final Pair pair) {
    for (final Field field : getFields(pair.expected.getClass())) {
      final String name = field.getDeclaringClass().getSimpleName() + "." + field.getName();
      if (ignoredFields.contains(name)) {
        continue;
      }
      try {
        open.add(
            new Pair(
                pair.path + "." + field.getName(),
                field.get(pair.expected),
                field.get(pair.actual)));
      } catch (final IllegalAccessException e) {
        throw new IllegalStateException(e);
      }
    }
  }

  /** Returns the fields that count, those of superclasses included. */
  static List<Field> getFields(final Class<?> type) {
    return FIELDS_BY_CLASS.computeIfAbsent(type, ObjectGraphDiff::findFields);
  }

  private static List<Field> findFields(final Class<?> type) {
    if (type.getName().startsWith("java")) {
      throw new IllegalArgumentException("Cannot compare a " + type.getName());
    }
    final List<Field> fields = new ArrayList<>();
    for (Class<?> c = type; c != null; c = c.getSuperclass()) {
      for (final Field field : c.getDeclaredFields()) {
        if (!Modifier.isStatic(field.getModifiers())
            && !Modifier.isTransient(field.getModifiers())) {
          field.setAccessible(true);
          fields.add(field);
        }
      }
    }
    return fields;
  }

  private void report(final Pair pair, final String difference) {
    differences.add(pair.path + ": " + difference);
  }
}
