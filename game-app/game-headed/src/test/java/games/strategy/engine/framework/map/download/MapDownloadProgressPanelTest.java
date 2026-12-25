package games.strategy.engine.framework.map.download;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.withSettings;

import org.junit.jupiter.api.Test;
import org.mockito.MockMakers;

class MapDownloadProgressPanelTest {
  private final DownloadCoordinator downloadCoordinator =
      mock(DownloadCoordinator.class, withSettings().mockMaker(MockMakers.INLINE));
  private final MapDownloadProgressPanel panel = new MapDownloadProgressPanel(downloadCoordinator);

  /** Disposing a window calls {@code removeNotify} on everything in it. */
  @Test
  void disposingTheWindowCancelsDownloads() {
    verify(downloadCoordinator, never()).cancelDownloads();

    panel.removeNotify();

    verify(downloadCoordinator).cancelDownloads();
    verify(downloadCoordinator).removeDownloadListener(panel);
  }
}
