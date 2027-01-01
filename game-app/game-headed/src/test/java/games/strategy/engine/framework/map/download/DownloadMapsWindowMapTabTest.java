package games.strategy.engine.framework.map.download;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.framework.map.file.system.loader.InstalledMap;
import games.strategy.engine.framework.map.file.system.loader.InstalledMapsListing;
import java.awt.Component;
import java.awt.Container;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.objenesis.ObjenesisStd;
import org.triplea.http.client.lobby.maps.listing.MapDownloadItem;
import org.triplea.map.description.file.MapDescriptionYaml;

class DownloadMapsWindowMapTabTest {
  @Test
  void nameOfAnUnknownMapIsShownAsText() throws Exception {
    runOnEdt(
        () ->
            assertThat(
                    DownloadMapsWindow.formatIgnoredPendingMapsMessage(
                        List.of("<b>Map</b> & more")))
                .contains("<li>&lt;b&gt;Map&lt;/b&gt; &amp; more</li>"));
  }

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
          mapStore.put(new ManagedMap(newDownload("mapName")));
          mapTab.setDirty();
          mapTab.refreshFromStore();
          assertThat(mapTab.isUpToDate()).isTrue();
          assertThat(mapTab.getContentPanel().getComponentCount()).isEqualTo(3);
        });
  }

  /// A removed map becomes AVAILABLE. A map becomes INSTALLED without DOWNLOADING in between
  /// when the window was opened to download it.
  @ParameterizedTest
  @EnumSource(
      value = ManagedMapStatus.class,
      names = {"AVAILABLE", "DOWNLOADING", "INSTALLED"})
  void mapLeavesUpdatesTabWhenItsUpdateIsNoLongerAvailable(final ManagedMapStatus newStatus)
      throws Exception {
    runOnEdt(
        () -> {
          final ManagedMapStore mapStore = new ManagedMapStore();
          mapStore.initialize(
              List.of(newDownload("first"), newDownload("second")),
              new InstalledMapsListing(List.of(newOutdatedMap("first"), newOutdatedMap("second"))));
          final DownloadMapsWindow window = newWindow(mapStore);
          final JTabbedPane tabs = window.newAvailableInstalledTabbedPanel();
          setField(window, "tabbedPane", tabs);
          mapStore.addMapStatusListener(window::handleMapStatusChange);
          tabs.setSelectedIndex(1);
          final JTable updatesTable = findTable((Container) tabs.getComponentAt(1)).orElseThrow();
          assertThat(updatesTable.getRowCount()).isEqualTo(2);

          mapStore.updateStatus(mapStore.getMapsByName(() -> List.of("first")), newStatus);

          assertThat(tabs.getTitleAt(1)).isEqualTo("Updates Available (1)");
          assertThat(updatesTable.getRowCount()).isEqualTo(1);
          assertThat(updatesTable.getValueAt(0, 0)).isEqualTo("second");
          mapStore.dispose();
        });
  }

  private static MapDownloadItem newDownload(final String mapName) {
    return MapDownloadItem.builder()
        .downloadUrl("url")
        .previewImageUrl("")
        .description("description")
        .mapName(mapName)
        .lastCommitDateEpochMilli(60L)
        .downloadSizeInBytes(100L)
        .build();
  }

  private static InstalledMap newOutdatedMap(final String mapName) {
    return InstalledMap.builder()
        .lastModifiedDate(Instant.EPOCH)
        .mapDescriptionYaml(
            MapDescriptionYaml.builder()
                .yamlFileLocation(Path.of("/local/file"))
                .mapName(mapName)
                .mapGameList(List.of())
                .build())
        .build();
  }

  private static Optional<JTable> findTable(final Container container) {
    for (final Component child : container.getComponents()) {
      if (child instanceof JTable table) {
        return Optional.of(table);
      }
      if (child instanceof Container childContainer) {
        final Optional<JTable> table = findTable(childContainer);
        if (table.isPresent()) {
          return table;
        }
      }
    }
    return Optional.empty();
  }

  /// The window is a JFrame which cannot be shown in headless tests, so only its map store is set.
  private static DownloadMapsWindow newWindow(final ManagedMapStore mapStore) throws Exception {
    final DownloadMapsWindowModel model = mock(DownloadMapsWindowModel.class);
    when(model.getMapStore()).thenReturn(mapStore);
    final DownloadMapsWindow window = new ObjenesisStd().newInstance(DownloadMapsWindow.class);
    setField(window, "downloadMapsWindowModel", model);
    return window;
  }

  private static void setField(
      final DownloadMapsWindow window, final String fieldName, final Object value)
      throws Exception {
    final Field field = DownloadMapsWindow.class.getDeclaredField(fieldName);
    field.setAccessible(true);
    field.set(window, value);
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
