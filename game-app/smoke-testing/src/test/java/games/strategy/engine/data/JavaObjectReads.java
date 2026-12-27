package games.strategy.engine.data;

import static com.google.common.base.Preconditions.checkState;

import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BinaryOperator;
import javax.annotation.Nullable;

/**
 * Notices every {@link ObjectInputStream} that is created in this JVM, on whatever thread. Each of
 * them asks the serial filter factory for its filter, and the build makes this class the factory. A
 * test can't do that itself, because it is only possible before the first stream is created.
 */
public final class JavaObjectReads implements BinaryOperator<ObjectInputFilter> {
  /** Null while nobody wants to know. */
  @Nullable private static volatile Queue<Throwable> reads;

  /** Returns a trace for each stream that was created while the action ran. */
  static List<Throwable> during(final Action action) throws Exception {
    checkState(
        ObjectInputFilter.Config.getSerialFilterFactory() instanceof JavaObjectReads,
        "Run with -Djdk.serialFilterFactory=%s",
        JavaObjectReads.class.getName());
    final Queue<Throwable> readsOfAction = new ConcurrentLinkedQueue<>();
    reads = readsOfAction;
    try {
      action.run();
    } finally {
      reads = null;
    }
    return List.copyOf(readsOfAction);
  }

  @Override
  public ObjectInputFilter apply(final ObjectInputFilter current, final ObjectInputFilter next) {
    final Queue<Throwable> currentReads = reads;
    if (currentReads != null) {
      currentReads.add(new Throwable("Created on " + Thread.currentThread().getName()));
    }
    return next;
  }

  @FunctionalInterface
  interface Action {
    void run() throws Exception;
  }
}
