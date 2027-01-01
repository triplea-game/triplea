package games.strategy.triplea.delegate;

import java.util.List;

/**
 * All it takes to create a step on an {@link ExecutionStack} again.
 *
 * @param name the kind of step. A save can hold the name, so it never changes.
 * @param shared the objects that the step was created with, above all those through which steps
 *     pass results on to each other, eg: the one that holds the dice. Steps that shared an object
 *     must share it again.
 * @param arguments the other values that the step was created with
 */
public record StepDescription(String name, List<Object> shared, List<String> arguments) {
  public StepDescription(final Enum<?> kind) {
    this(kind, List.of());
  }

  public StepDescription(final Enum<?> kind, final List<Object> shared, final String... arguments) {
    this(kind.name(), shared, List.of(arguments));
  }

  /** Returns the shared object of this type. */
  public <T> T getShared(final Class<T> type) {
    return shared.stream().filter(type::isInstance).map(type::cast).findAny().orElseThrow();
  }
}
