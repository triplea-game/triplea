package games.strategy.engine.auto.update;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.triplea.UrlConstants;
import games.strategy.triplea.settings.ClientSetting;
import java.awt.Component;
import java.net.URI;
import java.util.Optional;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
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
  static final String TITLE = "Update TripleA";

  /**
   * Offers an update that the player should have, or any newer build if they chose that. If the
   * last update failed, says so instead, as its installer may have ended without a word.
   */
  static void checkAtStartup(final Component parent) {
    final String version = ProductVersionReader.getCurrentVersion();
    final boolean updateFailed =
        ClientSetting.versionBeforeUpdate.getValue().filter(version::equals).isPresent();
    ClientSetting.versionBeforeUpdate.resetValue();
    if (updateFailed) {
      SwingComponents.showWarning(
          parent,
          TITLE,
          String.format(
"""
The last update did not finish. You still have %s.
Try again with 'Check for Updates', or get the new version from
%s""",
              version, UrlConstants.DOWNLOAD_WEBSITE));
    } else {
      check(parent, false);
    }
  }

  /** Offers any newer build, and tells the player if there is none. */
  public static void checkNow(final Component parent) {
    ThreadRunner.runInNewThread(() -> check(parent, true));
  }

  /** Tells the player why they need a newer version, with a button that looks for it. */
  public static void offerNeededUpdate(final Component parent, final String reason) {
    SwingUtilities.invokeLater(
        () -> {
          final int selectedOption =
              JOptionPane.showOptionDialog(
                  parent,
                  reason,
                  TITLE,
                  JOptionPane.DEFAULT_OPTION,
                  JOptionPane.WARNING_MESSAGE,
                  null,
                  new Object[] {"Update", "Not Now"},
                  "Update");
          if (selectedOption == 0) {
            checkNow(parent);
          }
        });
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

    final String updatesUrl = LatestVersionClient.getUpdateDescriptorUrl(server);
    final Optional<String> newVersion =
        hasUpdater() ? EngineUpdater.findNewVersion(updatesUrl) : Optional.empty();
    // An update closes TripleA, so it is offered on the start screen and in the lobby, not during a
    // game.
    if (newVersion.isEmpty() || !parent.isShowing()) {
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
      return;
    }
    final int selectedOption =
        JOptionPane.showOptionDialog(
            parent,
            String.format(
"""
TripleA %s is available. You have %s.
Update now? TripleA will close, and open again when it's done.""",
                newVersion.get(), version),
            TITLE,
            JOptionPane.DEFAULT_OPTION,
            JOptionPane.PLAIN_MESSAGE,
            null,
            new Object[] {"Update Now", "Not Now"},
            "Update Now");
    if (selectedOption == 0) {
      EngineUpdater.update(parent, updatesUrl, newVersion.get());
    }
  }

  /**
   * install4j's launcher sets the property that this looks for. A zip and a development build don't
   * have that launcher, and a hosted or joined game is not started by it.
   */
  @VisibleForTesting
  static boolean hasUpdater() {
    return ClientSetting.useInstall4jUpdater.getSetting()
        && System.getProperty("install4j.launcherId") != null;
  }
}
