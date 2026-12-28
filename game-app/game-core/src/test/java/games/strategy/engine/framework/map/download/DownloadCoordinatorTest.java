package games.strategy.engine.framework.map.download;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import org.junit.jupiter.api.Test;
import org.triplea.http.client.lobby.maps.listing.MapDownloadItem;

class DownloadCoordinatorTest extends AbstractClientSettingTestCase {
  @Test
  void failedDownloadCanBeTriedAgain() {
    final MapDownloadItem download =
        MapDownloadItem.builder()
            .downloadUrl("not-a-url")
            .previewImageUrl("")
            .description("description")
            .mapName("map")
            .lastCommitDateEpochMilli(60L)
            .downloadSizeInBytes(100L)
            .build();
    final DownloadListener listener = mock(DownloadListener.class);
    final DownloadCoordinator coordinator = new DownloadCoordinator();
    coordinator.addDownloadListener(listener);

    coordinator.accept(download);
    verify(listener, timeout(20_000)).downloadFailed(download);

    coordinator.accept(download);
    verify(listener, timeout(20_000).times(2)).downloadFailed(download);
  }
}
