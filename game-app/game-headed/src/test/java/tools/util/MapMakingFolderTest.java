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
  void usesRememberedFolderWhenItExists() throws Exception {
    final Path remembered = Files.createDirectory(tempDir.resolve("remembered"));
    final Path mapFolder = Files.createDirectory(tempDir.resolve("map"));

    assertThat(
            MapMakingFolder.choose(
                Optional.of(remembered), Optional.of(mapFolder), () -> tempDir.resolve("maps")))
        .isEqualTo(remembered);
  }

  @Test
  void usesMapFolderWhenRememberedFolderIsGone() throws Exception {
    final Path mapFolder = Files.createDirectory(tempDir.resolve("map"));

    assertThat(
            MapMakingFolder.choose(
                Optional.of(tempDir.resolve("deleted")),
                Optional.of(mapFolder),
                () -> tempDir.resolve("maps")))
        .isEqualTo(mapFolder);
  }

  @Test
  void usesDownloadedMapsFolderWhenNoOtherFolderExists() {
    final Path downloadedMaps = tempDir.resolve("maps");

    assertThat(
            MapMakingFolder.choose(
                Optional.empty(), Optional.of(tempDir.resolve("missing")), () -> downloadedMaps))
        .isEqualTo(downloadedMaps);
  }

  @Test
  void remembersChosenFolderOrFolderOfChosenFile() throws Exception {
    final Path folder = Files.createDirectory(tempDir.resolve("map"));

    assertThat(MapMakingFolder.folderOf(folder)).contains(folder);
    assertThat(MapMakingFolder.folderOf(folder.resolve("place.txt"))).contains(folder);
  }
}
