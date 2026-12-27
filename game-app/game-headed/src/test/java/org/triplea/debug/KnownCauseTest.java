package org.triplea.debug;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class KnownCauseTest {
  @ParameterizedTest
  @CsvSource({
    "java.io.IOException, There is not enough space on the disk, DISK_FULL",
    "java.nio.file.FileSystemException, /home/a.tsvg: No space left on device, DISK_FULL",
    "java.nio.file.AccessDeniedException, C:\\maps\\map, FILE_ACCESS_DENIED",
    "java.io.FileNotFoundException, C:\\a.txt (Access is denied), FILE_ACCESS_DENIED",
    "java.nio.file.FileSystemException, /mnt/a.tsvg: Read-only file system, FILE_ACCESS_DENIED",
    "java.lang.OutOfMemoryError, Java heap space, OUT_OF_MEMORY",
    "java.net.UnknownHostException, github.com, NO_CONNECTION",
    "java.util.zip.ZipException, Not in GZIP format, DAMAGED_ZIP",
  })
  void knownCauses(final String className, final String message, final KnownCause expected) {
    assertThat(KnownCause.find(List.of(exception(className, message)))).contains(expected);
  }

  @ParameterizedTest
  @CsvSource({
    "java.lang.NullPointerException,",
    "java.io.IOException, Stream closed",
    "java.nio.file.NoSuchFileException, C:\\maps\\map.yml",
  })
  void possibleBugsHaveNoKnownCause(final String className, final String message) {
    assertThat(KnownCause.find(List.of(exception(className, message)))).isEmpty();
  }

  @Test
  void causeOfAnotherExceptionIsFound() {
    assertThat(
            KnownCause.find(
                List.of(
                    exception("java.lang.IllegalStateException", "Failed to connect"),
                    exception("java.net.ConnectException", "Connection refused"))))
        .contains(KnownCause.NO_CONNECTION);
  }

  @Test
  void problemOfAnotherComputerHasNoKnownCause() {
    assertThat(
            KnownCause.find(
                List.of(
                    exception("java.lang.RuntimeException", "Exception on remote"),
                    exception("java.lang.OutOfMemoryError", "Java heap space"))))
        .isEmpty();
  }

  @Test
  void noException() {
    assertThat(KnownCause.find(List.of())).isEmpty();
  }

  private static ExceptionDetails exception(final String className, final String message) {
    return ExceptionDetails.builder()
        .exceptionClassName(className)
        .exceptionMessage(message)
        .build();
  }
}
