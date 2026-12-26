package games.strategy.engine.framework.startup.ui.panels.main.game.selector;

import static org.triplea.swing.SwingComponents.DialogWithLinksParams;
import static org.triplea.swing.SwingComponents.DialogWithLinksTypes;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.OtherMapVersion;
import games.strategy.engine.framework.SavedMapException;
import games.strategy.engine.framework.map.download.DownloadMapsWindow;
import games.strategy.engine.framework.map.file.system.loader.InstalledMapsListing;
import games.strategy.engine.framework.map.listing.MapListingFetcher;
import games.strategy.engine.framework.startup.ui.panels.main.game.selector.SavedMapQuestion.Answer;
import games.strategy.engine.framework.startup.ui.panels.main.game.selector.SavedMapQuestion.Download;
import games.strategy.engine.framework.ui.MainFrame;
import games.strategy.engine.framework.ui.background.BackgroundTaskRunner;
import games.strategy.engine.framework.ui.background.TaskRunner;
import games.strategy.triplea.UrlConstants;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import javax.swing.JOptionPane;
import lombok.RequiredArgsConstructor;
import org.triplea.http.client.lobby.maps.listing.MapDownloadItem;
import org.triplea.swing.SwingComponents;

/**
 * Loads a save game that a player opens. If its map is missing or installed in another version, or
 * if this version of the engine would alter the game, it asks the player what to do about that. Its
 * methods must be called on the event thread.
 */
@RequiredArgsConstructor
public final class SaveGameLoader {
  private final GameSelectorModel model;
  private final Path file;

  /** Runs in the background once the save is loaded, which can be after the map was downloaded. */
  private final Runnable whenLoaded;

  public void load() {
    load(OtherMapVersion.REFUSED);
  }

  @VisibleForTesting
  void load(final OtherMapVersion otherMapVersion) {
    TaskRunner.builder()
        .waitDialogTitle(I18n.text("setup.GameSelectorPanel.loadingSaveGame"))
        .exceptionHandler(
            e -> {
              if (e instanceof SavedMapException problem) {
                askAboutMap(problem);
              } else {
                showError(e);
              }
            })
        .build()
        .run(
            () -> {
              if (model.loadSave(file, otherMapVersion)) {
                whenLoaded.run();
              }
            });
  }

  private static void showError(final Exception e) {
    SwingComponents.showDialogWithLinks(
        DialogWithLinksParams.builder()
            .title(I18n.text("setup.GameSelectorPanel.loadFailed.title"))
            .dialogType(DialogWithLinksTypes.ERROR)
            .dialogText(
                I18n.text(
                    "setup.GameSelectorPanel.loadFailed",
                    e.getMessage(),
                    UrlConstants.GITHUB_ISSUES))
            .build());
  }

  /** Goes on after {@code problem} kept the save from being loaded. */
  public void askAboutMap(final SavedMapException problem) {
    final MapDownload download =
        problem.needsOtherMap()
            ? findDownload(problem.getMapName())
            : new MapDownload(Download.NONE, Optional.empty());
    switch (ask(SavedMapQuestion.about(problem, download.kind()))) {
      case DOWNLOAD, UPDATE ->
          DownloadMapsWindow.downloadAndRun(
              download.item().orElseThrow().getMapName(), this::loadAfterDownload);
      case OPEN_ANYWAY -> load(OtherMapVersion.ACCEPTED);
      case CANCEL -> {
        // the player keeps the game that was selected before
      }
    }
  }

  /**
   * The player doesn't have to wait for the download, and can be in another game by now. A save
   * that takes its place breaks that game for all of its players.
   */
  private void loadAfterDownload() {
    if (model.isCanSelect() && MainFrame.isFreeForSave()) {
      load();
      return;
    }
    SwingComponents.showDialog(
        null,
        I18n.text("startup.SavedMap.Dialog.Title"),
        new SavedMapQuestion(
                List.of(I18n.text("startup.SavedMap.MapIsReady", file.getFileName())), List.of())
            .toHtml());
  }

  private record MapDownload(Download kind, Optional<MapDownloadItem> item) {}

  private static MapDownload findDownload(final String mapName) {
    try {
      return BackgroundTaskRunner.runInBackgroundAndReturn(
          I18n.text("startup.SavedMap.CheckingForUpdate"),
          () -> findDownload(mapName, MapListingFetcher.getMapDownloadList()));
    } catch (final InterruptedException e) {
      // the player doesn't want to wait for the list
      return new MapDownload(Download.UNKNOWN, Optional.empty());
    }
  }

  private static MapDownload findDownload(
      final String mapName, final List<MapDownloadItem> downloads) {
    if (downloads.isEmpty()) {
      return new MapDownload(Download.UNKNOWN, Optional.empty());
    }
    final InstalledMapsListing installedMaps = InstalledMapsListing.parseMapFiles();
    final Optional<MapDownloadItem> item = installedMaps.findInstallOrUpdate(mapName, downloads);
    if (item.isEmpty()) {
      return new MapDownload(Download.NONE, item);
    }
    return new MapDownload(
        installedMaps.isMapInstalled(mapName) ? Download.UPDATE : Download.NEW_MAP, item);
  }

  private static Answer ask(final SavedMapQuestion question) {
    final int choice =
        JOptionPane.showOptionDialog(
            BackgroundTaskRunner.getMainFrame(),
            question.toHtml(),
            I18n.text("startup.SavedMap.Dialog.Title"),
            JOptionPane.DEFAULT_OPTION,
            JOptionPane.WARNING_MESSAGE,
            null,
            question.answers().toArray(),
            question.defaultAnswer());
    return choice == JOptionPane.CLOSED_OPTION ? Answer.CANCEL : question.answers().get(choice);
  }
}
