package games.strategy.engine.framework.map.download;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.framework.map.file.system.loader.InstalledMap;
import games.strategy.engine.framework.map.file.system.loader.InstalledMapsListing;
import java.awt.EventQueue;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.triplea.http.client.lobby.maps.listing.MapDownloadItem;
import org.triplea.map.description.file.MapDescriptionYaml;

class ManagedMapStoreTest {
  @Test
  void disposedStoreNoLongerListensToDownloadCoordinator() {
    final ManagedMapStore store = new ManagedMapStore();
    DownloadCoordinator.instance.addDownloadListener(store);
    assertThat(DownloadCoordinator.instance.hasDownloadListener(store)).isTrue();

    store.dispose();

    assertThat(DownloadCoordinator.instance.hasDownloadListener(store)).isFalse();
  }

  @Test
  void mapIsOfferedAgainAfterItsDownloadFailed() throws Exception {
    final MapDownloadItem newMap = newDownload("new map");
    final MapDownloadItem outdatedMap = newDownload("outdated map");
    final InstalledMap installedMap =
        InstalledMap.builder()
            .lastModifiedDate(Instant.EPOCH)
            .mapDescriptionYaml(
                MapDescriptionYaml.builder()
                    .yamlFileLocation(Path.of("/local/file"))
                    .mapName("outdated map")
                    .mapGameList(List.of())
                    .build())
            .build();
    final ManagedMapStore store = new ManagedMapStore();
    store.initialize(List.of(newMap, outdatedMap), new InstalledMapsListing(List.of(installedMap)));
    store.updateStatus(List.copyOf(store.getAll()), ManagedMapStatus.DOWNLOADING);

    store.downloadFailed(newMap);
    store.downloadFailed(outdatedMap);
    EventQueue.invokeAndWait(() -> {});

    assertThat(store.getByStatus(ManagedMapStatus.AVAILABLE))
        .extracting(ManagedMap::getMapName)
        .containsExactly("new map");
    assertThat(store.getByStatus(ManagedMapStatus.UPDATE_AVAILABLE))
        .extracting(ManagedMap::getMapName)
        .containsExactly("outdated map");
    store.dispose();
  }

  private static MapDownloadItem newDownload(final String mapName) {
    return MapDownloadItem.builder()
        .downloadUrl("")
        .previewImageUrl("")
        .description("description")
        .mapName(mapName)
        .lastCommitDateEpochMilli(60L)
        .downloadSizeInBytes(100L)
        .build();
  }
}
