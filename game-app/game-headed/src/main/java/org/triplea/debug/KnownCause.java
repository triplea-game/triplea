package org.triplea.debug;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * Causes of errors that are on the player's side, not bugs in TripleA, with how to fix them. Keep
 * this list to causes that are certain: an error with a known cause cannot be uploaded as a bug.
 */
@AllArgsConstructor
@Getter
enum KnownCause {
  // shortcut: Windows translates these texts, so other languages than English still get a bug
  // report; compare the free disk space when that shows up in the reports
  DISK_FULL(
      "Your disk is full",
      "Delete files you no longer need or empty the trash, then try again.",
      Set.of(),
      Set.of("not enough space on the disk", "No space left on device", "Disk quota exceeded")),
  FILE_ACCESS_DENIED(
      "TripleA was not allowed to use a file or folder",
"""
Close other programs that may be using it, such as a virus scanner, then try again.
If that does not help, check that you are allowed to change files in that folder.""",
      Set.of("java.nio.file.AccessDeniedException", "java.nio.file.ReadOnlyFileSystemException"),
      Set.of("being used by another process", "(Access is denied)", "(Permission denied)")),
  OUT_OF_MEMORY(
      "TripleA ran out of memory",
      "Save your game if you still can, then close TripleA and start it again.",
      Set.of("java.lang.OutOfMemoryError"),
      Set.of()),
  PORT_NOT_AVAILABLE(
      "TripleA could not open a network port",
"""
Close other TripleA windows and other programs that may use the same port,
or choose another port, then try again.""",
      Set.of("java.net.BindException"),
      Set.of()),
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
      Set.of()),
  DAMAGED_ZIP(
      "A file is damaged or of the wrong type",
      "Check that you chose the right file. If you did, download or copy it again.",
      Set.of("java.util.zip.ZipException"),
      Set.of());

  private final String title;
  private final String howToFix;
  private final Set<String> exceptionClassNames;
  private final Set<String> exceptionMessageParts;

  static Optional<KnownCause> find(final List<ExceptionDetails> exceptions) {
    return Arrays.stream(values())
        .filter(cause -> exceptions.stream().anyMatch(cause::matches))
        .findFirst();
  }

  private boolean matches(final ExceptionDetails exception) {
    final String message = Optional.ofNullable(exception.getExceptionMessage()).orElse("");
    return exceptionClassNames.contains(exception.getExceptionClassName())
        || exceptionMessageParts.stream().anyMatch(message::contains);
  }
}
