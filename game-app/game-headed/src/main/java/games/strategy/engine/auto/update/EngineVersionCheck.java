package games.strategy.engine.auto.update;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.triplea.UrlConstants;
import games.strategy.triplea.settings.ClientSetting;
import java.awt.Component;
import java.net.URI;
import java.util.Optional;
import javax.swing.JOptionPane;
import lombok.experimental.UtilityClass;
import org.triplea.awt.OpenFileUtility;
import org.triplea.config.product.ProductVersionReader;
import org.triplea.http.client.latest.version.LatestVersionClient;
import org.triplea.http.client.latest.version.LatestVersionResponse;
import org.triplea.http.client.latest.version.LatestVersionResponse.RecommendedAction;
import org.triplea.java.ThreadRunner;
import org.triplea.swing.JEditorPaneWithClickableLinks;
import org.triplea.swing.SwingComponents;

/** Asks the server for a newer version of TripleA, and offers it to the player. */
@UtilityClass
public class EngineVersionCheck {
  private static final String TITLE = "Update TripleA";

  /** Offers an update that the player should have, or any newer build if they chose that. */
  static void checkAtStartup(final Component parent) {
    check(parent, false);
  }

  /** Offers any newer build, and tells the player if there is none. */
  public static void checkNow(final Component parent) {
    ThreadRunner.runInNewThread(() -> check(parent, true));
  }

  @VisibleForTesting
  static void check(final Component parent, final boolean askedByPlayer) {
    final URI server = ClientSetting.lobbyUri.getValueOrThrow();
    final String version = ProductVersionReader.getCurrentVersion();
    final Optional<LatestVersionResponse> answer =
        askedByPlayer || ClientSetting.updateToEveryBuild.getSetting()
            ? LatestVersionClient.fetchLatestBuild(server, version)
            : LatestVersionClient.fetchLatestVersion(server, version);

    if (answer.isEmpty()) {
      if (askedByPlayer) {
        SwingComponents.showError(
            parent,
            TITLE,
            "Could not reach the TripleA server. Check your internet connection, or see\n"
                + UrlConstants.DOWNLOAD_WEBSITE);
      }
      return;
    }
    final LatestVersionResponse response = answer.get();
    if (response.getRecommendedUpdateAction().equals(RecommendedAction.NO_UPDATE.toString())) {
      if (askedByPlayer) {
        SwingComponents.showDialog(
            parent, TITLE, "There is no newer version of TripleA. You have " + version + ".");
      }
      return;
    }

    final int selectedOption =
        JOptionPane.showOptionDialog(
            parent,
            new JEditorPaneWithClickableLinks(response.getUpgradeMessageHtml()),
            TITLE,
            JOptionPane.DEFAULT_OPTION,
            JOptionPane.PLAIN_MESSAGE,
            null,
            new Object[] {"Open Download Page"},
            null);
    if (selectedOption == 0) {
      OpenFileUtility.openUrl(parent, response.getDownloadPageUrl());
    }
  }
}
