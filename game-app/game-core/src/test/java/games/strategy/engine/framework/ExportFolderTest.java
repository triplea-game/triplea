package games.strategy.engine.framework;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class ExportFolderTest {
  @TempDir Path tempDir;

  @Test
  void usesRememberedFolderWhenItExists() throws Exception {
    final Path remembered = Files.createDirectory(tempDir.resolve("remembered"));
    final Path fallback = tempDir.resolve("exports");

    assertThat(ExportFolder.existingOrDefault(Optional.of(remembered), fallback))
        .isEqualTo(remembered);
    assertThat(fallback).doesNotExist();
  }

  @Test
  void createsFallbackWhenRememberedFolderIsGone() {
    final Path fallback = tempDir.resolve("triplea").resolve("exports");

    assertThat(ExportFolder.existingOrDefault(Optional.of(tempDir.resolve("deleted")), fallback))
        .isEqualTo(fallback);
    assertThat(fallback).isDirectory();
  }

  @Test
  void createsFallbackWhenNothingRemembered() {
    final Path fallback = tempDir.resolve("exports");

    assertThat(ExportFolder.existingOrDefault(Optional.empty(), fallback)).isEqualTo(fallback);
    assertThat(fallback).isDirectory();
  }
}
