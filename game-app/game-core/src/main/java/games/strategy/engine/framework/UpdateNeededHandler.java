package games.strategy.engine.framework;

import com.google.common.base.Preconditions;
import java.util.function.Consumer;
import lombok.extern.slf4j.Slf4j;

/**
 * Process-wide handler for something that only a newer version of TripleA can do, eg: open a save
 * from that version. Logs the explanation unless a UI registers a handler that offers the update.
 */
@Slf4j
public final class UpdateNeededHandler {
  private static volatile Consumer<String> handler = log::warn;

  private UpdateNeededHandler() {}

  public static void setHandler(final Consumer<String> handler) {
    UpdateNeededHandler.handler = Preconditions.checkNotNull(handler);
  }

  public static void handle(final String explanation) {
    handler.accept(explanation);
  }
}
