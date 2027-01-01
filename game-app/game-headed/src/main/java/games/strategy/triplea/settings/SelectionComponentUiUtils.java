package games.strategy.triplea.settings;

import static com.google.common.base.Preconditions.checkNotNull;

import com.google.common.base.Strings;
import games.strategy.engine.framework.I18n;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * A collection of methods useful for implementing the UI component of a {@link SelectionComponent}.
 */
public final class SelectionComponentUiUtils {
  private SelectionComponentUiUtils() {}

  /** Converts {@code path} into a string suitable for display in the UI. */
  public static String toString(final Optional<Path> path) {
    checkNotNull(path);

    return path.map(it -> it.toAbsolutePath().toString()).orElse("");
  }

  /** Reads an address such as {@code https://host/path}; empty if it isn't one. */
  static Optional<URI> parseAbsoluteUri(final String text) {
    try {
      return Optional.of(new URI(text.trim())).filter(URI::isAbsolute);
    } catch (final URISyntaxException e) {
      return Optional.empty();
    }
  }

  /**
   * The first line of why a sign-in failed, without the username the forum may quote back. The
   * reason itself is in English, like all errors of the forum.
   */
  static String toSignInProblem(final RuntimeException failure, final String username) {
    return Strings.nullToEmpty(failure.getMessage())
        .lines()
        .findFirst()
        .map(line -> line.replace(username, "you entered"))
        .orElse(I18n.text("settings.SelectionComponentUiUtils.unknownError"));
  }
}
