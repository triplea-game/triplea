package org.triplea.web.socket;

import com.google.common.annotations.VisibleForTesting;
import java.util.Arrays;
import java.util.function.LongSupplier;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.triplea.java.StringUtils;

/**
 * Logs what clients do. A client can cause a line with each message, and have part of the message
 * in it, so the number and the length of lines are limited. Otherwise one client could fill the
 * disk. Says how many lines it left out.
 *
 * <p>Use 'info' for what a client does, because a player who hosts would see a warning as a dialog.
 */
@RequiredArgsConstructor(onConstructor_ = @VisibleForTesting)
public final class LimitedLog {
  private static final int MAX_LINES_PER_MINUTE = 60;
  private static final long MINUTE_NANOS = 60_000_000_000L;
  private static final int MAX_ARGUMENT_LENGTH = 500;

  private final Logger log;
  private final LongSupplier nanoTime;

  private long minuteStart;
  private int linesInMinute = 0;
  private long linesLeftOut = 0;

  /** Logs under the name of a class, as {@code @Slf4j} does. */
  public LimitedLog(final Class<?> owner) {
    this(LoggerFactory.getLogger(owner), System::nanoTime);
  }

  /** Takes the same arguments as {@link Logger#info(String, Object...)}. */
  public void info(final String format, final Object... arguments) {
    if (mayLog()) {
      log.info(format, Arrays.stream(arguments).map(LimitedLog::toShortText).toArray());
    }
  }

  /** Logs an error of our own. */
  void error(final String message, final Throwable error) {
    if (mayLog()) {
      log.error(message, error);
    }
  }

  private boolean mayLog() {
    final long leftOutBefore;
    synchronized (this) {
      final long now = nanoTime.getAsLong();
      if (linesInMinute == 0 || now - minuteStart >= MINUTE_NANOS) {
        minuteStart = now;
        linesInMinute = 0;
      }
      if (linesInMinute == MAX_LINES_PER_MINUTE) {
        linesLeftOut++;
        return false;
      }
      linesInMinute++;
      leftOutBefore = linesLeftOut;
      linesLeftOut = 0;
    }
    if (leftOutBefore > 0) {
      log.info("Left out {} lines about clients", leftOutBefore);
    }
    return true;
  }

  /** Without line breaks, with which a client could make up lines of its own. */
  private static String toShortText(final Object argument) {
    return StringUtils.truncate(String.valueOf(argument), MAX_ARGUMENT_LENGTH)
        .replaceAll("\\p{Cntrl}", " ");
  }
}
