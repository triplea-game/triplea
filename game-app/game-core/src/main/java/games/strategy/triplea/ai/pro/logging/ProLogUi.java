package games.strategy.triplea.ai.pro.logging;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import lombok.experimental.UtilityClass;
import org.triplea.config.product.ProductVersionReader;

/** Routes Pro AI log output to a log sink or to the attached {@link ProLogDisplay}, if any. */
@UtilityClass
public final class ProLogUi {
  private static String currentName = "";
  private static int currentRound = 0;
  private static volatile Consumer<String> logSink = null;
  private static volatile ProLogDisplay logDisplay = null;

  /** Sends AI log messages to {@code sink} instead of the display; null restores the display. */
  public static void setLogSink(final @Nullable Consumer<String> sink) {
    logSink = sink;
  }

  /** Attaches the display that shows AI log output; null detaches it. */
  public static void setLogDisplay(final @Nullable ProLogDisplay display) {
    logDisplay = display;
  }

  static boolean hasReceiver() {
    return logSink != null || logDisplay != null;
  }

  static void notifyAiLogMessage(final String message) {
    final Consumer<String> sink = logSink;
    if (sink != null) {
      sink.accept(message);
      return;
    }
    final ProLogDisplay display = logDisplay;
    if (display != null) {
      display.addMessage(message);
    }
  }

  /** Starts the log of a round, with a header line, when {@code player} has none for it yet. */
  public static void notifyStartOfRound(final GameState data, final GamePlayer player) {
    final ProLogDisplay display = logDisplay;
    if (display == null) {
      return;
    }
    final int round = data.getSequence().getRound();
    final String name = player.getName();
    if (round != currentRound || !name.equals(currentName)) {
      currentRound = round;
      currentName = name;
      display.notifyNewRound(round, name);
      display.addMessage(buildLogHeader(data, player));
    }
  }

  /** Says where a log comes from, so that it still makes sense when pasted into a bug report. */
  @VisibleForTesting
  static String buildLogHeader(final GameState data, final GamePlayer player) {
    return String.format(
        "TripleA %s, Map: %s, Game: %s, Player: %s, Round: %s",
        ProductVersionReader.getCurrentVersion(),
        data.getMapName(),
        data.getGameName(),
        player.getName(),
        data.getSequence().getRound());
  }
}
