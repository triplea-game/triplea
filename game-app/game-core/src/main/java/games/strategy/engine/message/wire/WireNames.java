package games.strategy.engine.message.wire;

import games.strategy.engine.data.Named;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import lombok.experimental.UtilityClass;
import org.triplea.java.collections.IntegerMap;

/**
 * Converts what a map defines, eg: production rules or techs, to names in a message and back. The
 * receiver refuses a name that its game does not have.
 */
@UtilityClass
public class WireNames {
  public static List<String> of(final Collection<? extends Named> entities) {
    return entities.stream().map(Named::getName).toList();
  }

  /** Returns how many of each entity there are, by name. */
  public static Map<String, Integer> of(final IntegerMap<? extends Named> numbers) {
    final Map<String, Integer> result = new LinkedHashMap<>();
    numbers.entrySet().forEach(entry -> result.put(entry.getKey().getName(), entry.getValue()));
    return result;
  }

  /**
   * Returns the entity with this name.
   *
   * @param finder Returns null if there is none.
   */
  public static <T> T resolve(final String name, final Function<String, T> finder) {
    final T entity = finder.apply(name);
    if (entity == null) {
      throw new IllegalStateException("Unknown name: " + name);
    }
    return entity;
  }

  public static <T> List<T> resolve(
      final Collection<String> names, final Function<String, T> finder) {
    final List<T> result = new ArrayList<>();
    names.forEach(name -> result.add(resolve(name, finder)));
    return result;
  }

  public static <T> IntegerMap<T> resolve(
      final Map<String, Integer> numbers, final Function<String, T> finder) {
    final IntegerMap<T> result = new IntegerMap<>();
    numbers.forEach((name, number) -> result.put(resolve(name, finder), number));
    return result;
  }
}
