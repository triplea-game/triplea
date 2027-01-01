package org.triplea.report;

import lombok.experimental.UtilityClass;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reports what went wrong to those who need to know: the player, the TripleA developers or only the
 * log file. Use this instead of a logger: in the game client a logged warning or error opens a
 * dialog.
 */
@UtilityClass
public class Report {
  private static final StackWalker STACK_WALKER =
      StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

  /**
   * An action failed and we cannot tell why. The player sees what failed and can send a bug report.
   *
   * @param action What we tried to do, completes the sentence "Failed to ...", eg: "save the game".
   */
  public static void failed(final String action, final Throwable cause) {
    loggerOf(STACK_WALKER.getCallerClass()).error("Failed to {}", action, cause);
  }

  /** Something happened that never should. The player can send a bug report. */
  public static void bug(final String description) {
    loggerOf(STACK_WALKER.getCallerClass()).error(description);
  }

  /**
   * Tells the player about a problem that is not a bug. Use plain language: many players do not
   * know technical terms.
   */
  public static void tellPlayer(final String whatHappened, final String howToFix) {
    loggerOf(STACK_WALKER.getCallerClass()).warn("{}\n\n{}", whatHappened, howToFix);
  }

  /** Writes to the log file for developers. The player sees nothing. */
  public static void log(final String message, final Object... arguments) {
    loggerOf(STACK_WALKER.getCallerClass()).info(message, arguments);
  }

  /** The class that reports is in the title of a bug report, so log in its name. */
  private static Logger loggerOf(final Class<?> reportingClass) {
    return LoggerFactory.getLogger(reportingClass);
  }
}
