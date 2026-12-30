package org.triplea.io;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@SuppressWarnings("InnerClassMayBeStatic")
final class FileUtilsTest {
  @Nested
  final class ListFilesTest {
    @Test
    void shouldReturnFileCollectionWhenTargetIsDirectory() throws Exception {
      final Path tempDir = Files.createTempDirectory(null);
      Files.createFile(tempDir.resolve("file1"));
      Files.createFile(tempDir.resolve("file2"));
      Files.createFile(tempDir.resolve("file3"));

      assertThat(FileUtils.listFiles(tempDir))
          .containsExactlyInAnyOrder(
              tempDir.resolve("file1"), tempDir.resolve("file2"), tempDir.resolve("file3"));
    }

    @Test
    void shouldReturnEmptyCollectionWhenTargetIsNotDirectory() throws Exception {
      final Path tempDir = Files.createTempDirectory(null);
      final Path file1 = Files.createFile(tempDir.resolve("file1"));

      assertThat(FileUtils.listFiles(file1)).isEmpty();
    }

    @Test
    void shouldReturnEmptyCollectionWhenDirectoryIsEmpty() throws Exception {
      final Path tempDir = Files.createTempDirectory(null);

      assertThat(FileUtils.listFiles(tempDir)).isEmpty();
    }
  }

  @Test
  @DisplayName("Verify we can read file contents with ISO-8859-1 encoded characters")
  void readContents() {
    final Path testFilePath = getPathOfResource("ISO-8859-1-test-file.txt");

    final Optional<String> contentRead = FileUtils.readContents(testFilePath);

    assertThat(contentRead).isPresent();
  }

  @Nested
  class FindFileInParentFolder {

    @Test
    void fileDoesNotExist() {
      final Optional<Path> result =
          FileUtils.findFileInParentFolders(Path.of(""), "does not exist");
      assertThat(result).isEmpty();
    }

    @Test
    void fileExists() {
      // Folder structure:
      // |- test-folder-path/
      //   |- touch-parent
      //   |- child1/
      //      |- child2/
      //         |- touch-file
      final Path testFolderPath = getPathOfResource("test-folder-path");
      final Path child1 = testFolderPath.resolve("child1");
      final Path child2 = child1.resolve("child2");

      assertThat(FileUtils.findFileInParentFolders(child2, "touch-file"))
          .as("child2 folder contains 'touch-file'")
          .contains(child2.resolve("touch-file"));

      assertThat(FileUtils.findFileInParentFolders(child1, "touch-file"))
          .as("child1 nor parents do not contain'touch-file'")
          .isEmpty();

      assertThat(FileUtils.findFileInParentFolders(child1, "touch-parent"))
          .as("all three test folder contain 'touch-parent' at a top level")
          .contains(testFolderPath.resolve("touch-parent"));

      assertThat(FileUtils.findFileInParentFolders(child2, "touch-parent"))
          .contains(testFolderPath.resolve("touch-parent"));

      assertThat(FileUtils.findFileInParentFolders(testFolderPath, "touch-parent"))
          .contains(testFolderPath.resolve("touch-parent"));
    }
  }

  @Nested
  class Find {
    // Folder structure:
    // |- test-folder-path/
    //   |- test-file
    //   |- child1/
    //      |- child2/
    //         |- test-file
    final Path testFolderPath = getPathOfResource("test-folder-path");
    final Path child1 = testFolderPath.resolve("child1");
    final Path child2 = child1.resolve("child2");

    @Test
    void findClosestToRootDepth1() {
      assertThat(FileUtils.findClosestToRoot(child2, 1, "test-file"))
          .contains(child2.resolve("test-file"));
    }

    @Test
    void findClosestToRootDepth3() {
      assertThat(FileUtils.findClosestToRoot(testFolderPath, 3, "test-file"))
          .contains(testFolderPath.resolve("test-file"));
    }

    @Test
    void findDepth1() {
      assertThat(FileUtils.find(child2, 1, "test-file"))
          .containsExactly(child2.resolve("test-file"));
    }

    @Test
    void findDepth3() {
      assertThat(FileUtils.find(testFolderPath, 3, "test-file"))
          .containsExactly(testFolderPath.resolve("test-file"), child2.resolve("test-file"));
    }
  }

  /**
   * Creates a non-empty directory, run delete, verify directory is deleted. Linux systems will fail
   * the delete operation if the directory is not empty, this test verifies that we do a recursive
   * delete before removing the directory.
   */
  @Test
  void deleteDirectory() throws IOException {
    final Path directory = Path.of("directory");
    Files.createDirectory(directory);
    // create a file in the directory so that it is non-empty
    Files.createFile(directory.resolve("touch-file"));
    assertThat(Files.exists(directory)).as("Precondition, make sure the directory exists").isTrue();

    FileUtils.deleteDirectory(directory);

    assertThat(Files.exists(directory)).isFalse();
  }

  @Test
  void getLastModifiedForFileThatDoesNotExist() {
    final Path doesNotExist = Path.of("DNE");

    assertThat(FileUtils.getLastModified(doesNotExist)).isEmpty();
  }

  @Test
  void getLastModified() throws IOException {
    final Path tempFile = Files.createTempFile("test", "txt");

    assertThat(FileUtils.getLastModified(tempFile))
        .hasValueSatisfying(
            lastModified ->
                assertThat(lastModified).isCloseTo(Instant.now(), within(5, ChronoUnit.SECONDS)));
  }

  @Test
  void accessDeniedIsRetried() throws IOException {
    final AtomicInteger attempts = new AtomicInteger();

    FileUtils.retryOnAccessDenied(
        () -> {
          if (attempts.incrementAndGet() == 1) {
            throw new AccessDeniedException("map");
          }
        });

    assertThat(attempts).hasValue(2);
  }

  @Test
  void permanentAccessDeniedIsReported() {
    assertThatThrownBy(
            () ->
                FileUtils.retryOnAccessDenied(
                    () -> {
                      throw new AccessDeniedException("map");
                    }))
        .isInstanceOf(AccessDeniedException.class);
  }

  private Path getPathOfResource(String name) {
    try {
      return Path.of(FileUtilsTest.class.getClassLoader().getResource(name).toURI());
    } catch (URISyntaxException e) {
      throw new IllegalStateException(e);
    }
  }
}
