package games.strategy.engine.framework.map.download;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.framework.map.file.system.loader.InstalledMapsListing;
import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.objenesis.ObjenesisStd;
import org.triplea.http.client.lobby.maps.listing.MapDownloadItem;

class DownloadMapsWindowMapTabTest {
  private static final MapDownloadItem TEST_MAP =
      MapDownloadItem.builder()
          .downloadUrl("url")
          .previewImageUrl("")
          .description("description")
          .mapName("mapName")
          .lastCommitDateEpochMilli(60L)
          .downloadSizeInBytes(100L)
          .build();

  @Test
  void tabStartedWithoutMapsCanBeRefreshed() throws Exception {
    runOnEdt(
        () -> {
          final ManagedMapStore mapStore = new ManagedMapStore();
          mapStore.initialize(List.of(), new InstalledMapsListing(List.of()));
          final DownloadMapsWindow.MapTab mapTab =
              newWindow(mapStore)
              .new MapTab(true, DownloadMapsWindow.MapAction.INSTALL, ManagedMapStatus.AVAILABLE);

          // selecting the tab again while it is still empty
          mapTab.refreshFromStore();
          assertThat(mapTab.isUpToDate()).isFalse();

          // a removed map shows up again in the tab
          mapStore.put(new ManagedMap(TEST_MAP));
          mapTab.setDirty();
          mapTab.refreshFromStore();
          assertThat(mapTab.isUpToDate()).isTrue();
          assertThat(mapTab.getContentPanel().getComponentCount()).isEqualTo(3);
        });
  }

  /// The window is a JFrame which cannot be shown in headless tests, so only its map store is set.
  private static DownloadMapsWindow newWindow(final ManagedMapStore mapStore) throws Exception {
    final DownloadMapsWindowModel model = mock(DownloadMapsWindowModel.class);
    when(model.getMapStore()).thenReturn(mapStore);
    final DownloadMapsWindow window = new ObjenesisStd().newInstance(DownloadMapsWindow.class);
    final Field modelField = DownloadMapsWindow.class.getDeclaredField("downloadMapsWindowModel");
    modelField.setAccessible(true);
    modelField.set(window, model);
    return window;
  }

  private interface EdtTask {
    void run() throws Exception;
  }

  private static void runOnEdt(final EdtTask task) throws Exception {
    final AtomicReference<Throwable> failure = new AtomicReference<>();
    SwingUtilities.invokeAndWait(
        () -> {
          try {
            task.run();
          } catch (final Throwable e) {
            failure.set(e);
          }
        });
    if (failure.get() instanceof Exception e) {
      throw e;
    }
    if (failure.get() instanceof Error e) {
      throw e;
    }
  }
}
