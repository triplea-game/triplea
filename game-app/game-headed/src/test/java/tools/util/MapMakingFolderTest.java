package tools.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class MapMakingFolderTest {
  @TempDir Path tempDir;

  @Test
  void usesFolderPassedByToolOverSelectedMapFolder() throws Exception {
    final Path folder = Files.createDirectory(tempDir.resolve("images"));
    final Path selected = Files.createDirectory(tempDir.resolve("map"));

    assertThat(
            MapMakingFolder.choose(
                Optional.of(folder), Optional.of(selected), () -> tempDir.resolve("maps")))
        .isEqualTo(folder);
  }

  @Test
  void usesSelectedMapFolderWhenToolPassesNoFolder() throws Exception {
    final Path selected = Files.createDirectory(tempDir.resolve("map"));

    assertThat(
            MapMakingFolder.choose(
                Optional.empty(), Optional.of(selected), () -> tempDir.resolve("maps")))
        .isEqualTo(selected);
  }

  @Test
  void usesDownloadedMapsFolderWhenSelectedMapFolderWasDeleted() {
    final Path downloadedMaps = tempDir.resolve("maps");

    assertThat(
            MapMakingFolder.choose(
                Optional.empty(), Optional.of(tempDir.resolve("deleted")), () -> downloadedMaps))
        .isEqualTo(downloadedMaps);
  }

  @Test
  void usesDownloadedMapsFolderWhenNoMapFolderWasSelected() {
    final Path downloadedMaps = tempDir.resolve("maps");

    assertThat(MapMakingFolder.choose(Optional.empty(), Optional.empty(), () -> downloadedMaps))
        .isEqualTo(downloadedMaps);
  }
}
