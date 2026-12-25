package games.strategy.engine.framework;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.data.gameparser.XmlGameElementMapper;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.triplea.delegate.EditDelegate;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The delegate types that a text save can contain: every type that a map can use, plus the edit
 * delegate, which the engine adds to each game itself. A type's label is its simple class name.
 */
final class TextGameDataDelegates {

  private static final Map<String, Supplier<IDelegate>> FACTORIES_BY_LABEL = newFactories();

  private TextGameDataDelegates() {}

  private static Map<String, Supplier<IDelegate>> newFactories() {
    final Map<String, Supplier<IDelegate>> factories = new HashMap<>();
    for (final Supplier<IDelegate> factory : new XmlGameElementMapper().getDelegateFactories()) {
      factories.put(labelOf(factory.get()), factory);
    }
    factories.put(labelOf(new EditDelegate()), EditDelegate::new);
    return Map.copyOf(factories);
  }

  private static String labelOf(final IDelegate delegate) {
    return delegate.getClass().getSimpleName();
  }

  /**
   * Returns the label to save for {@code delegate}.
   *
   * @throws IOException if {@link #newDelegate} could not read the label back.
   */
  static String toLabel(final IDelegate delegate) throws IOException {
    final String label = labelOf(delegate);
    if (!FACTORIES_BY_LABEL.containsKey(label)) {
      throw new IOException("Cannot save a delegate of type " + delegate.getClass().getName());
    }
    return label;
  }

  /** Creates the delegate, not yet initialized, that {@code label} stands for. */
  static IDelegate newDelegate(final String label) throws IOException {
    final Supplier<IDelegate> factory = FACTORIES_BY_LABEL.get(label);
    if (factory == null) {
      throw new IOException("Save contains an unknown delegate type: " + label);
    }
    return factory.get();
  }

  @VisibleForTesting
  static Set<String> labels() {
    return FACTORIES_BY_LABEL.keySet();
  }
}
