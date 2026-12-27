package games.strategy.engine.message.json;

import games.strategy.engine.message.ConnectionLostException;
import games.strategy.engine.message.RemoteFailureException;
import games.strategy.engine.message.RemoteNotFoundException;
import javax.annotation.Nullable;
import org.triplea.java.StringUtils;

/**
 * What the caller on another node learns of a request that failed: a code for the causes that
 * callers tell apart, and a text for people. The exception itself, with its trace, stays on the
 * node where it was thrown.
 */
public record RemoteError(@Nullable String code, @Nullable String text) {
  private static final String CONNECTION_LOST = "connectionLost";
  private static final String REMOTE_NOT_FOUND = "remoteNotFound";
  private static final String REFUSED = "refused";
  private static final String FAILED = "failed";
  private static final int MAX_TEXT_LENGTH = 2000;

  static RemoteError of(final Throwable exception) {
    return switch (exception) {
      case ConnectionLostException e -> new RemoteError(CONNECTION_LOST, e.getMessage());
      case RemoteNotFoundException e -> new RemoteError(REMOTE_NOT_FOUND, e.getMessage());
      case MessageRefusedException e -> new RemoteError(REFUSED, e.getMessage());
      default -> new RemoteError(FAILED, exception.toString());
    };
  }

  /** Treats a code of a later version as a general failure. */
  public Throwable toException() {
    final String message = StringUtils.truncate(text, MAX_TEXT_LENGTH);
    return switch (code) {
      case CONNECTION_LOST -> new ConnectionLostException(message);
      case REMOTE_NOT_FOUND -> new RemoteNotFoundException(message);
      case REFUSED -> new MessageRefusedException(message);
      case null, default -> new RemoteFailureException(message);
    };
  }
}
