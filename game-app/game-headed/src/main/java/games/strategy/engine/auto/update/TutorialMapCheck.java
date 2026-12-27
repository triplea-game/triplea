package games.strategy.engine.auto.update;

import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.map.download.DownloadMapsWindow;
import games.strategy.engine.framework.map.download.MapDownloadController;
import org.triplea.swing.SwingComponents;

final class TutorialMapCheck {
  private TutorialMapCheck() {}

  static void checkForTutorialMap() {
    final boolean promptToDownloadTutorialMap =
        MapDownloadController.shouldPromptToDownloadTutorialMap();
    MapDownloadController.preventPromptToDownloadTutorialMap();
    if (!promptToDownloadTutorialMap) {
      return;
    }

    SwingComponents.promptUser(
        I18n.text("setup.TutorialMapCheck.title"),
        I18n.text("setup.TutorialMapCheck.message"),
        () -> DownloadMapsWindow.showDownloadMapsWindowAndDownload("Tutorial"));
  }
}
