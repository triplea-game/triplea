package org.triplea.map.description.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MapDescriptionYamlGeneratorRunnerTest {

  @Test
  void generatesOnlyForMapsWithoutYamlInEitherLayout(@TempDir final Path downloadedMaps)
      throws IOException {
    final Path nestedMap = downloadedMaps.resolve("nested");
    givenGameXml(nestedMap.resolve("nested-main"));
    Files.writeString(
        nestedMap.resolve("nested-main").resolve("map.yml"),
        """
        map_name: nested
        games:
        - game_name: some game
          file_name: game.xml
        """);
    for (int i = 0; i < 5; i++) {
      givenGameXml(downloadedMaps.resolve("legacy" + i));
    }

    MapDescriptionYamlGeneratorRunner.builder()
        .downloadedMapsFolder(downloadedMaps)
        .progressIndicator(Runnable::run)
        .build()
        .generateYamlFiles();

    assertThat(downloadedMaps.resolve("legacy0").resolve("map.yml")).exists();
    assertThat(nestedMap.resolve("map.yml"))
        .as("The map already has a map.yml one folder down, a second one would shadow it")
        .doesNotExist();
  }

  @Test
  void generatesForSingleMapWithoutProgressIndicator(@TempDir final Path downloadedMaps)
      throws IOException {
    givenGameXml(downloadedMaps.resolve("legacy"));

    MapDescriptionYamlGeneratorRunner.builder()
        .downloadedMapsFolder(downloadedMaps)
        .progressIndicator(task -> fail("One map is too quick to show progress for"))
        .build()
        .generateYamlFiles();

    assertThat(downloadedMaps.resolve("legacy").resolve("map.yml")).exists();
  }

  private static void givenGameXml(final Path mapFolder) throws IOException {
    final Path games = Files.createDirectories(mapFolder.resolve("games"));
    Files.writeString(games.resolve("game.xml"), "<game><info name=\"some game\"/></game>");
  }
}
