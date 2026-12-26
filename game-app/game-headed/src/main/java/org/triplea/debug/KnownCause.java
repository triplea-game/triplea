package org.triplea.debug;

import static games.strategy.engine.message.RemoteMethodCallResults.EXCEPTION_ON_REMOTE;

import com.google.common.annotations.VisibleForTesting;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * Causes of errors that the player can do something about, with how to fix them. An error with one
 * of these causes cannot be uploaded as a bug, unless TripleA may be to blame for it too.
 */
@AllArgsConstructor
@Getter
enum KnownCause {
  // shortcut: Windows translates the message parts of this and the next cause, so they are not
  // found
  // in other languages than English; compare the free disk space when that shows up in the reports
  DISK_FULL(
      "Your disk is full",
      "Delete files you no longer need or empty the trash, then try again.",
      Set.of(),
      Set.of("not enough space on the disk", "No space left on device", "Disk quota exceeded"),
      false),
  FILE_ACCESS_DENIED(
      "TripleA was not allowed to use a file or folder",
"""
Close other programs that may be using it, such as a virus scanner, then try again.
If that does not help, check that you are allowed to change files in that folder.""",
      Set.of("java.nio.file.AccessDeniedException"),
      Set.of(
          "being used by another process",
          "(Access is denied)",
          "(Permission denied)",
          "Read-only file system"),
      true),
  OUT_OF_MEMORY(
      "TripleA ran out of memory",
      "Save your game if you still can, then close TripleA and start it again.",
      Set.of("java.lang.OutOfMemoryError"),
      Set.of(),
      true),
  NO_CONNECTION(
      "TripleA could not connect",
"""
Check that your internet connection works, then try again.
If it does work, the other computer may be offline: try again later.""",
      Set.of(
          "java.net.ConnectException",
          "java.net.NoRouteToHostException",
          "java.net.SocketTimeoutException",
          "java.net.UnknownHostException",
          "org.apache.http.conn.ConnectTimeoutException",
          "org.apache.http.conn.HttpHostConnectException"),
      Set.of(),
      false),
  DAMAGED_ZIP(
      "A file is damaged or of the wrong type",
      "Check that you chose the right file. If you did, download or copy it again.",
      Set.of("java.util.zip.ZipException"),
      Set.of(),
      false);

  private final String title;
  private final String howToFix;
  private final Set<String> exceptionClassNames;
  private final Set<String> exceptionMessageParts;
  private final boolean possibleBug;

  /** Finds nothing for a warning: its message already says how to fix the problem. */
  static Optional<KnownCause> find(final LoggerRecord logRecord) {
    return logRecord.isError() ? find(logRecord.getExceptions()) : Optional.empty();
  }

  static boolean canBeUploaded(final LoggerRecord logRecord) {
    return logRecord.isError() && find(logRecord).map(KnownCause::isPossibleBug).orElse(true);
  }

  @VisibleForTesting
  static Optional<KnownCause> find(final List<ExceptionDetails> exceptions) {
    // What failed on another computer cannot be fixed on this one.
    if (exceptions.stream().anyMatch(e -> EXCEPTION_ON_REMOTE.equals(e.getExceptionMessage()))) {
      return Optional.empty();
    }
    return Arrays.stream(values())
        .filter(cause -> exceptions.stream().anyMatch(cause::matches))
        .findFirst();
  }

  boolean matches(final ExceptionDetails exception) {
    final String message = Optional.ofNullable(exception.getExceptionMessage()).orElse("");
    return exceptionClassNames.contains(exception.getExceptionClassName())
        || exceptionMessageParts.stream().anyMatch(message::contains);
  }
}
