package games.strategy.engine.data.changefactory;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.collect.ImmutableListMultimap;
import com.google.common.io.Resources;
import com.google.common.primitives.Primitives;
import games.strategy.engine.data.DynamicallyModifiable;
import games.strategy.engine.data.IAttachment;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import lombok.experimental.UtilityClass;
import org.triplea.java.collections.IntegerMap;
import org.triplea.util.Triple;
import org.triplea.util.Tuple;

/**
 * Checks values against the types of the properties of units and attachments, eg: {@code
 * List<Unit>}. A property doesn't know its type, so it is taken from the setter: the method called
 * {@code set} and the name of the property, in any case.
 */
@UtilityClass
class PropertyTypes {
  /**
   * The names that properties had in older releases, with their present names, eg: {@code
   * Map.of("oldName", "newName")}. Saves have them.
   */
  private static final Map<String, String> OLD_NAMES = Map.of();

  /** Every name that a property ever had in a release, by the class of its owner. */
  private static final ImmutableListMultimap<String, String> NAMES_BY_OWNER = readNames();

  private static final Map<Property, Method> SETTERS = new ConcurrentHashMap<>();

  private record Property(Class<?> owner, String name) {}

  /** Each line is the class of the owner, the name, and the type of the values. */
  private static ImmutableListMultimap<String, String> readNames() {
    try {
      return Resources.readLines(
              Resources.getResource(PropertyTypes.class, "properties-in-saves.txt"),
              StandardCharsets.UTF_8)
          .stream()
          .map(line -> line.split("[. ]", 3))
          .collect(ImmutableListMultimap.toImmutableListMultimap(line -> line[0], line -> line[1]));
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Returns the present names of all properties that a change of {@code owner} can set. */
  static List<String> getNames(final DynamicallyModifiable owner) {
    return NAMES_BY_OWNER.get(owner.getClass().getSimpleName()).stream()
        .map(name -> getPresentName(owner, name))
        .distinct()
        .toList();
  }

  /** Returns the present name of the property that a save calls {@code name}. */
  static String getPresentName(final DynamicallyModifiable owner, final String name) {
    return owner.getProperty(name).isPresent() ? name : OLD_NAMES.getOrDefault(name, name);
  }

  /**
   * Refuses a value that the property cannot have, and any value for a property that cannot be
   * changed. Null is fine for an entity, a text or a collection, but not for a number or a flag,
   * unless its setter allows it.
   *
   * @throws IllegalArgumentException if it refuses the value, or if the owner has no such property.
   */
  static void checkValue(
      final DynamicallyModifiable owner, final String property, final @Nullable Object value) {
    if (!owner.getPropertyOrThrow(property).isReadWrite()) {
      throw new IllegalArgumentException("Property cannot be changed: " + property);
    }
    if (value instanceof String && owner instanceof IAttachment) {
      // the attachment parses it, as it does the values in the XML of a map
      return;
    }
    final Method setter = getSetter(owner, property);
    final Type type = setter.getGenericParameterTypes()[0];
    if (value == null
        ? !allowsNull(type) && !setter.getParameters()[0].isAnnotationPresent(Nullable.class)
        : !isInstance(type, value)) {
      throw new IllegalArgumentException(
          "Property '" + property + "' is a " + type.getTypeName() + ", not: " + value);
    }
  }

  @VisibleForTesting
  static Type getValueType(final DynamicallyModifiable owner, final String property) {
    return getSetter(owner, property).getGenericParameterTypes()[0];
  }

  private static Method getSetter(final DynamicallyModifiable owner, final String property) {
    return SETTERS.computeIfAbsent(
        new Property(owner.getClass(), property), PropertyTypes::findSetter);
  }

  private static Method findSetter(final Property property) {
    return Stream.<Class<?>>iterate(property.owner, Objects::nonNull, Class::getSuperclass)
        .flatMap(type -> Arrays.stream(type.getDeclaredMethods()))
        .filter(method -> method.getName().equalsIgnoreCase("set" + property.name))
        .filter(method -> method.getParameterCount() == 1)
        // the one that parses a text comes last, as most properties have another one
        .min(Comparator.comparing(method -> method.getParameterTypes()[0] == String.class))
        .orElseThrow(() -> new IllegalStateException("No setter for " + property));
  }

  private static boolean allowsNull(final Type type) {
    return !(type instanceof Class<?> c
        && (Primitives.isWrapperType(Primitives.wrap(c)) || Number.class.isAssignableFrom(c)));
  }

  private static boolean isInstance(final Type type, final @Nullable Object value) {
    if (!(type instanceof ParameterizedType generic)) {
      return Primitives.wrap((Class<?>) type).isInstance(value)
          && !(value instanceof Object[] array && Arrays.asList(array).contains(null));
    }
    final Type[] parts = generic.getActualTypeArguments();
    return ((Class<?>) generic.getRawType()).isInstance(value)
        && switch (value) {
          case Collection<?> elements -> areInstances(parts[0], elements);
          case Map<?, ?> map ->
              areInstances(parts[0], map.keySet()) && areInstances(parts[1], map.values());
          case IntegerMap<?> map -> areInstances(parts[0], map.keySet());
          case Tuple<?, ?> tuple ->
              isPart(parts[0], tuple.getFirst()) && isPart(parts[1], tuple.getSecond());
          case Triple<?, ?, ?> triple ->
              isPart(parts[0], triple.getFirst())
                  && isPart(parts[1], triple.getSecond())
                  && isPart(parts[2], triple.getThird());
          default -> throw new IllegalStateException("No check for the parts of " + type);
        };
  }

  private static boolean areInstances(final Type type, final Collection<?> values) {
    return values.stream().allMatch(value -> isInstance(type, value));
  }

  private static boolean isPart(final Type type, final @Nullable Object value) {
    return value == null ? allowsNull(type) : isInstance(type, value);
  }
}
