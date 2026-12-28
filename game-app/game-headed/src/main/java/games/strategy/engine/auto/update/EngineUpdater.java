package games.strategy.engine.auto.update;

import com.google.common.annotations.VisibleForTesting;
import com.install4j.api.context.UserCanceledException;
import com.install4j.api.launcher.ApplicationLauncher;
import com.install4j.api.update.ApplicationDisplayMode;
import com.install4j.api.update.UpdateChecker;
import com.install4j.api.update.UpdateDescriptorEntry;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.ui.MainFrame;
import games.strategy.triplea.UrlConstants;
import games.strategy.triplea.settings.ClientSetting;
import java.awt.Component;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;
import org.triplea.config.product.ProductVersionReader;
import org.triplea.swing.SwingComponents;
import org.triplea.util.ExitStatus;

/**
 * Replaces this version with the newest one, through the application 'Updater' in
 * 'build.install4j'. Can't be loaded unless {@link EngineVersionCheck#hasUpdater()}, as install4j's
 * launcher brings the classes that this one needs.
 */
@Slf4j
@UtilityClass
class EngineUpdater {
  @VisibleForTesting static final String UPDATER_ID = "900";

  /** Empty if the server has nothing newer for this system, or can't be reached. */
  static Optional<String> findNewVersion(final String updatesUrl) {
    try {
      return Optional.ofNullable(
              UpdateChecker.getUpdateDescriptor(updatesUrl, ApplicationDisplayMode.UNATTENDED)
                  .getPossibleUpdateEntry())
          .map(UpdateDescriptorEntry::getNewVersion);
    } catch (final IOException | UserCanceledException e) {
      log.info("Could not read {}", updatesUrl, e);
      return Optional.empty();
    }
  }

  /**
   * Ends this process, unless the player cancels or the update fails.
   *
   * @param parent The window of the start screen or the lobby.
   */
  static void update(final Component parent, final String updatesUrl, final String newVersion) {
    if (!isOnlyProcess(parent)) {
      return;
    }
    // The end of this process would cut off a game that is started during the download.
    SwingUtilities.invokeLater(() -> parent.setVisible(false));
    try {
      final AtomicInteger exitCode = new AtomicInteger();
      // Not in a process of its own: with '-q', install4j sets up an empty font there on Linux, so
      // the player could not read its windows.
      ApplicationLauncher.launchApplicationInProcess(
          UPDATER_ID,
          new String[] {
            "-q",
            "-splash",
            I18n.text("setup.EngineUpdater.downloading", newVersion),
            "-alerts",
            "-VupdatesUrl=" + updatesUrl
          },
          new ApplicationLauncher.Callback() {
            @Override
            public void exited(final int exitValue) {
              exitCode.set(exitValue);
            }

            @Override
            public void prepareShutdown() {}
          },
          ApplicationLauncher.WindowMode.FRAME,
          null);
      if (exitCode.get() != 0 || !isOnlyProcess(parent)) {
        // The updater itself tells the player if something went wrong.
        return;
      }
      ClientSetting.versionBeforeUpdate.setValue(ProductVersionReader.getCurrentVersion());
      ClientSetting.flush();
      // '-wait' gives this process the time to end, as Windows can't replace files in use.
      UpdateChecker.executeScheduledUpdate(
          List.of(
              "-q",
              "-splash",
              I18n.text("setup.EngineUpdater.updating"),
              "-alerts",
              "-wait",
              "60",
              "-VtripleaUpdate=true"),
          true,
          ExitStatus.SUCCESS::exit);
      throw new IOException("install4j did not start the installer of " + newVersion);
    } catch (final IOException e) {
      log.warn("Could not update", e);
      SwingComponents.showError(
          parent,
          I18n.text("setup.EngineVersionCheck.title"),
          I18n.text("setup.EngineUpdater.notStarted", UrlConstants.DOWNLOAD_WEBSITE));
    } finally {
      ClientSetting.versionBeforeUpdate.resetValue();
      SwingUtilities.invokeLater(
          () -> {
            // The lobby closes its window when it loses the connection.
            if (parent.isDisplayable()) {
              parent.setVisible(true);
            } else {
              MainFrame.show();
            }
          });
    }
  }

  private static boolean isOnlyProcess(final Component parent) {
    while (OtherTripleAProcesses.isAnyRunning()) {
      final int selectedOption =
          JOptionPane.showConfirmDialog(
              parent,
              I18n.text("setup.EngineUpdater.otherWindow"),
              I18n.text("setup.EngineVersionCheck.title"),
              JOptionPane.OK_CANCEL_OPTION,
              JOptionPane.WARNING_MESSAGE);
      if (selectedOption != JOptionPane.OK_OPTION) {
        return false;
      }
    }
    return true;
  }
}
