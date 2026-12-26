package games.strategy.engine.framework.map.file.system.loader;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.triplea.http.client.lobby.maps.listing.MapDownloadItem;
import org.triplea.map.description.file.MapDescriptionYaml;

class InstalledMapsListingTest {

  final InstalledMapsListing installedMapsListing =
      new InstalledMapsListing(
          List.of(
              InstalledMap.builder()
                  .mapDescriptionYaml(
                      MapDescriptionYaml.builder()
                          .yamlFileLocation(Path.of("/path/map0/map.yml"))
                          .mapName("map-name0")
                          .game(
                              MapDescriptionYaml.MapGame.builder()
                                  .gameName("aGame0")
                                  .xmlFileName("path.xml")
                                  .build())
                          .build())
                  .lastModifiedDate(Instant.now())
                  .build(),
              InstalledMap.builder()
                  .mapDescriptionYaml(
                      MapDescriptionYaml.builder()
                          .yamlFileLocation(Path.of("/path/map1/map.yml"))
                          .mapName("map-name1")
                          .game(
                              MapDescriptionYaml.MapGame.builder()
                                  .gameName("gameName0")
                                  .xmlFileName("path0.xml")
                                  .build())
                          .game(
                              MapDescriptionYaml.MapGame.builder()
                                  .gameName("gameName1")
                                  .xmlFileName("path1.xml")
                                  .build())
                          .build())
                  .lastModifiedDate(Instant.now())
                  .build()));

  @Test
  void getSortedGamesList() {
    final List<String> sortedGameNames = installedMapsListing.getSortedGameList();

    assertThat(sortedGameNames).hasSize(3);
    assertThat(sortedGameNames).contains("aGame0", "gameName0", "gameName1");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "DNE",
        "map_name", // does not quite match, missing trailing 0
        "map-name", // does not quite match, missing trailing 0
        "map",
        "name0"
      })
  void isMapInstalled_NegativeCases(final String mapName) {
    assertThat(installedMapsListing.isMapInstalled(mapName)).isFalse();
  }

  /** Verify match is not case sensitive with insignificant characters ignored */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "MAP NAME0",
        "MAP_NAME0",
        "MAP-NAME0",
        "map name0",
        "map_name0",
        "map-name0",
        "mapname0",
        "MAPNAME0"
      })
  void isMapInstalled_PositiveCases(final String mapName) {
    assertThat(installedMapsListing.isMapInstalled(mapName)).isTrue();
  }

  /**
   * We have 2 installed maps and are presented with a list of updates for those maps. Both
   * installed maps have an updated date of 'now', one of the maps available is updated 3 months
   * ago, and the other 3 months in the future. The map with an available future update should show
   * up as out of date (there is a newer version available for download).
   */
  @Test
  void getOutODate() {
    // map-name0 -> most recent version available is older
    // map-name1 -> most recent version available is newer

    final Map<MapDownloadItem, InstalledMap> results =
        installedMapsListing.findOutOfDateMaps(
            List.of(
                MapDownloadItem.builder()
                    .mapName("map-name0")
                    .lastCommitDateEpochMilli(
                        Instant.now().minus(90, ChronoUnit.DAYS).toEpochMilli())
                    .downloadUrl("url")
                    .description("description")
                    .previewImageUrl("url")
                    .downloadSizeInBytes(333L)
                    .build(),
                MapDownloadItem.builder()
                    .mapName("map-name1")
                    .lastCommitDateEpochMilli(
                        Instant.now().plus(90, ChronoUnit.DAYS).toEpochMilli())
                    .downloadUrl("url")
                    .description("description")
                    .previewImageUrl("url")
                    .downloadSizeInBytes(888L)
                    .build()));

    assertThat(results.values()).extracting(InstalledMap::getMapName).doesNotContain("map-name0");
    assertThat(results.values()).extracting(InstalledMap::getMapName).contains("map-name1");
  }

  @Test
  void updateIsFoundForOutOfDateMap() {
    final MapDownloadItem update = download("Map Name0", Instant.now().plus(1, ChronoUnit.DAYS));

    assertThat(
            installedMapsListing.findInstallOrUpdate(
                "map-name0", List.of(download("map-name1", Instant.now()), update)))
        .contains(update);
  }

  @Test
  void noUpdateIsFoundForMapThatIsUpToDate() {
    final MapDownloadItem older = download("map-name0", Instant.now().minus(1, ChronoUnit.DAYS));

    assertThat(installedMapsListing.findInstallOrUpdate("map-name0", List.of(older))).isEmpty();
  }

  @Test
  void noUpdateIsFoundOnceItWentToAnotherFolder() {
    final Instant updated = Instant.now();
    final InstalledMap old = installedIn("my_map", updated.minus(1, ChronoUnit.DAYS));
    final InstalledMap current = installedIn("map", updated);
    final MapDownloadItem download = download("map", updated);

    assertThat(new InstalledMapsListing(List.of(old)).findInstallOrUpdate("map", List.of(download)))
        .contains(download);
    assertThat(
            new InstalledMapsListing(List.of(old, current))
                .findInstallOrUpdate("map", List.of(download)))
        .isEmpty();
  }

  private static InstalledMap installedIn(final String folder, final Instant lastModified) {
    return InstalledMap.builder()
        .mapDescriptionYaml(
            MapDescriptionYaml.builder()
                .yamlFileLocation(Path.of("/path", folder, "map.yml"))
                .mapName("map")
                .game(
                    MapDescriptionYaml.MapGame.builder()
                        .gameName("game")
                        .xmlFileName("game.xml")
                        .build())
                .build())
        .lastModifiedDate(lastModified)
        .build();
  }

  @Test
  void downloadIsFoundForMissingMapWhateverItsAge() {
    final MapDownloadItem old = download("missing-map", Instant.now().minus(1, ChronoUnit.DAYS));

    assertThat(installedMapsListing.findInstallOrUpdate("Missing Map", List.of(old))).contains(old);
  }

  @Test
  void nothingIsFoundForMapThatCannotBeDownloaded() {
    assertThat(
            installedMapsListing.findInstallOrUpdate(
                "missing-map", List.of(download("map-name1", Instant.now()))))
        .isEmpty();
  }

  private static MapDownloadItem download(final String mapName, final Instant lastCommitDate) {
    return MapDownloadItem.builder()
        .mapName(mapName)
        .lastCommitDateEpochMilli(lastCommitDate.toEpochMilli())
        .downloadUrl("url")
        .description("description")
        .previewImageUrl("url")
        .downloadSizeInBytes(333L)
        .build();
  }

  @Test
  void findPreviewImageForMapName_FindsPreviewBesideMapYaml(@TempDir final Path mapFolder)
      throws IOException {
    final Path preview = Files.createFile(mapFolder.resolve("preview.png"));

    assertThat(listingWithMapIn(mapFolder).findPreviewImageForMapName("MAP NAME"))
        .contains(preview);
  }

  @Test
  void findPreviewImageForMapName_EmptyWhenMapHasNoPreview(@TempDir final Path mapFolder) {
    assertThat(listingWithMapIn(mapFolder).findPreviewImageForMapName("map name")).isEmpty();
  }

  @Test
  void findPreviewImageForMapName_EmptyWhenMapIsNotInstalled(@TempDir final Path mapFolder)
      throws IOException {
    Files.createFile(mapFolder.resolve("preview.png"));

    assertThat(listingWithMapIn(mapFolder).findPreviewImageForMapName("other map")).isEmpty();
  }

  private static InstalledMapsListing listingWithMapIn(final Path mapFolder) {
    return new InstalledMapsListing(
        List.of(
            InstalledMap.builder()
                .mapDescriptionYaml(
                    MapDescriptionYaml.builder()
                        .yamlFileLocation(mapFolder.resolve("map.yml"))
                        .mapName("map_name")
                        .game(
                            MapDescriptionYaml.MapGame.builder()
                                .gameName("game")
                                .xmlFileName("game.xml")
                                .build())
                        .build())
                .build()));
  }
}
