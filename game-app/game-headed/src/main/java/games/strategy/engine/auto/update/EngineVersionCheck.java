package games.strategy.engine.auto.update;

import static games.strategy.engine.framework.CliProperties.TRIPLEA_OPENED_BY_INSTALLER;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.UrlConstants;
import games.strategy.triplea.settings.ClientSetting;
import java.awt.Component;
import java.net.URI;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import lombok.experimental.UtilityClass;
import org.triplea.awt.OpenFileUtility;
import org.triplea.config.product.ProductVersionReader;
import org.triplea.http.client.latest.version.LatestVersionClient;
import org.triplea.http.client.latest.version.LatestVersionResponse;
import org.triplea.http.client.latest.version.LatestVersionResponse.RecommendedAction;
import org.triplea.java.ThreadRunner;
import org.triplea.swing.JEditorPaneWithClickableLinks;
import org.triplea.swing.SwingComponents;
import org.triplea.util.ExitStatus;

/** Asks the server for a newer version of TripleA, and offers it to the player. */
@UtilityClass
public class EngineVersionCheck {
  /**
   * Installs an update that {@link #checkAtStartup} has downloaded at an earlier start, and ends
   * this process. Also ends it if an update is being installed already. Call this before any window
   * opens.
   *
   * @param isOpeningFile Whether TripleA was started with a save or map, which the new version
   *     would not know about.
   */
  public static void installScheduledUpdate(final BooleanSupplier isOpeningFile) {
    if (!hasUpdater()) {
      return;
    }
    if (isBeingReplaced()) {
      final JDialog message =
          new JOptionPane(I18n.text("setup.EngineVersionCheck.beingUpdated"))
              .createDialog(I18n.text("setup.EngineVersionCheck.title"));
      // This process uses files that the installer replaces, so it can't wait for a click.
      new Timer(3000, e -> message.dispose()).start();
      message.setVisible(true);
      ExitStatus.SUCCESS.exit();
    }
    EngineUpdater.installScheduledUpdate(isOpeningFile);
  }

  /**
   * Gets an update that the player should have, or any newer build if they chose that: downloads it
   * for the next start, or offers it if that does not work. If the last update failed, says so
   * instead, as its installer may have ended without a word.
   */
  static void checkAtStartup(final Component parent) {
    final String version = ProductVersionReader.getCurrentVersion();
    final boolean updateFailed = hasLastUpdateFailed();
    ClientSetting.versionBeforeUpdate.resetValue();
    if (updateFailed) {
      SwingComponents.showWarning(
          parent,
          I18n.text("setup.EngineVersionCheck.title"),
          I18n.text(
              "setup.EngineVersionCheck.lastUpdateFailed", version, UrlConstants.DOWNLOAD_WEBSITE));
    } else {
      check(parent, false);
    }
  }

  /**
   * The installer opens the new version shortly before its own end, and up to #15508 without saying
   * so. That one must not wait, only the version that is still being replaced.
   */
  @VisibleForTesting
  static boolean isBeingReplaced() {
    return System.getProperty(TRIPLEA_OPENED_BY_INSTALLER) == null
        && hasLastUpdateFailed()
        && OtherTripleAProcesses.isInstallerRunning();
  }

  static boolean hasLastUpdateFailed() {
    return ClientSetting.versionBeforeUpdate
        .getValue()
        .filter(ProductVersionReader.getCurrentVersion()::equals)
        .isPresent();
  }

  /** Offers any newer build, and tells the player if there is none. */
  public static void checkNow(final Component parent) {
    ThreadRunner.runInNewThread(() -> check(parent, true));
  }

  /** Tells the player why they need a newer version, with a button that looks for it. */
  public static void offerNeededUpdate(final Component parent, final String reason) {
    SwingUtilities.invokeLater(
        () -> {
          final String update = I18n.text("setup.EngineVersionCheck.update");
          final int selectedOption =
              JOptionPane.showOptionDialog(
                  parent,
                  reason,
                  I18n.text("setup.EngineVersionCheck.title"),
                  JOptionPane.DEFAULT_OPTION,
                  JOptionPane.WARNING_MESSAGE,
                  null,
                  new Object[] {update, I18n.text("setup.EngineVersionCheck.notNow")},
                  update);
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
            I18n.text("setup.EngineVersionCheck.title"),
            I18n.text("setup.EngineVersionCheck.serverUnreachable", UrlConstants.DOWNLOAD_WEBSITE));
      }
      return;
    }
    final LatestVersionResponse response = answer.get();
    if (response.getRecommendedUpdateAction().equals(RecommendedAction.NO_UPDATE.toString())) {
      if (askedByPlayer) {
        SwingComponents.showDialog(
            parent,
            I18n.text("setup.EngineVersionCheck.title"),
            I18n.text("setup.EngineVersionCheck.noNewerVersion", version));
      }
      return;
    }

    final String updatesUrl = LatestVersionClient.getUpdateDescriptorUrl(server);
    final Optional<String> newVersion =
        hasUpdater() ? EngineUpdater.findNewVersion(updatesUrl) : Optional.empty();
    if (newVersion.isPresent() && !askedByPlayer && EngineUpdater.canInstallQuietly()) {
      EngineUpdater.downloadForNextStart(
          updatesUrl,
          () -> {
            // By now, a game may run, or TripleA may be closing.
            if (parent.isShowing()) {
              offerUpdate(parent, updatesUrl, newVersion.get());
            }
          });
      return;
    }
    // An update closes TripleA, so it is offered on the start screen and in the lobby, not during a
    // game.
    if (newVersion.isEmpty() || !parent.isShowing()) {
      final int selectedOption =
          JOptionPane.showOptionDialog(
              parent,
              new JEditorPaneWithClickableLinks(response.getUpgradeMessageHtml()),
              I18n.text("setup.EngineVersionCheck.title"),
              JOptionPane.DEFAULT_OPTION,
              JOptionPane.PLAIN_MESSAGE,
              null,
              new Object[] {I18n.text("setup.EngineVersionCheck.openDownloadPage")},
              null);
      if (selectedOption == 0) {
        OpenFileUtility.openUrl(parent, response.getDownloadPageUrl());
      }
      return;
    }
    offerUpdate(parent, updatesUrl, newVersion.get());
  }

  private static void offerUpdate(
      final Component parent, final String updatesUrl, final String newVersion) {
    final String updateNow = I18n.text("setup.EngineVersionCheck.updateNow");
    final int selectedOption =
        JOptionPane.showOptionDialog(
            parent,
            I18n.text(
                "setup.EngineVersionCheck.offer",
                newVersion,
                ProductVersionReader.getCurrentVersion()),
            I18n.text("setup.EngineVersionCheck.title"),
            JOptionPane.DEFAULT_OPTION,
            JOptionPane.PLAIN_MESSAGE,
            null,
            new Object[] {
              updateNow, I18n.text("setup.EngineVersionCheck.notNow"),
            },
            updateNow);
    if (selectedOption == 0) {
      EngineUpdater.update(parent, updatesUrl, newVersion);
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
