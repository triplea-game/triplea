package games.strategy.engine.auto.update;

import static games.strategy.engine.framework.CliProperties.TRIPLEA_OPENED_BY_INSTALLER;

import com.google.common.annotations.VisibleForTesting;
import com.install4j.api.Util;
import com.install4j.api.context.UserCanceledException;
import com.install4j.api.launcher.ApplicationLauncher;
import com.install4j.api.update.ApplicationDisplayMode;
import com.install4j.api.update.UpdateChecker;
import com.install4j.api.update.UpdateDescriptorEntry;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.system.SystemProperties;
import games.strategy.engine.framework.ui.MainFrame;
import games.strategy.triplea.UrlConstants;
import games.strategy.triplea.settings.ClientSetting;
import java.awt.Component;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;
import org.triplea.config.product.ProductVersionReader;
import org.triplea.swing.SwingComponents;
import org.triplea.util.ExitStatus;

/**
 * Replaces this version with the newest one, through the application 'Updater' in
 * 'build.install4j', either right away or at the next start. Can't be loaded unless {@link
 * EngineVersionCheck#hasUpdater()}, as install4j's launcher brings the classes that this one needs.
 */
@Slf4j
@UtilityClass
class EngineUpdater {
  @VisibleForTesting static final String UPDATER_ID = "900";

  /** The 'Updater' tells the address of its download with this. */
  @VisibleForTesting static final String ADDRESS_PROPERTY = "triplea.update.address";

  /** Empty if the server has nothing newer for this system, or can't be reached. */
  static Optional<String> findNewVersion(final String updatesUrl) {
    return findUpdate(updatesUrl).map(UpdateDescriptorEntry::getNewVersion);
  }

  private static Optional<UpdateDescriptorEntry> findUpdate(final String updatesUrl) {
    try {
      return Optional.ofNullable(
          UpdateChecker.getUpdateDescriptor(updatesUrl, ApplicationDisplayMode.UNATTENDED)
              .getPossibleUpdateEntry());
    } catch (final IOException | UserCanceledException e) {
      log.info("Could not read {}", updatesUrl, e);
      return Optional.empty();
    }
  }

  /** Also true if it could not be installed. */
  private static boolean isNewestDownloaded(final String updatesUrl) {
    return findUpdate(updatesUrl).filter(UpdateDescriptorEntry::isDownloaded).isPresent();
  }

  /** False where install4j would ask for a password, eg in 'C:\\Program Files'. */
  static boolean canInstallQuietly() {
    final Path java = Path.of(SystemProperties.getJavaHome());
    for (Path folder = java; folder != null; folder = folder.getParent()) {
      if (folder.toString().endsWith(".app")) {
        // On macOS, install4j replaces the whole app. Outside the home folder, it asks all players
        // who are not administrators, even if the folder is writable.
        return (folder.startsWith(SystemProperties.getUserHome()) || Util.isAdminGroup())
            && Util.isDirectoryWritable(folder.toFile())
            && Util.isDirectoryWritable(folder.getParent().toFile());
      }
    }
    return Util.isDirectoryWritable(java.getParent().toFile());
  }

  /** Returns at once, and shows nothing. {@link #installScheduledUpdate} does the rest. */
  static void downloadForNextStart(final String updatesUrl, final Runnable onFailure) {
    final Thread download =
        Thread.ofVirtual()
            .start(
                () -> {
                  if (!downloadNewest(updatesUrl)) {
                    onFailure.run();
                  }
                });
    // install4j keeps a closed TripleA running until the download is complete. An interrupt ends
    // the download, but only that of a virtual thread.
    ExitStatus.addExitAction(download::interrupt);
  }

  /** False if that failed. */
  @VisibleForTesting
  static boolean downloadNewest(final String updatesUrl) {
    final Optional<UpdateDescriptorEntry> downloaded =
        findUpdate(updatesUrl).filter(UpdateDescriptorEntry::isDownloaded);
    if (downloaded.isPresent()) {
      // install4j tries a failed installation again after a day. A new download would not wait.
      // The address is missing if TripleA ended right after the download.
      ClientSetting.downloadedUpdate.setValueAndFlush(downloaded.get().getURL().toExternalForm());
      return true;
    }
    return runUpdater(updatesUrl) == 0;
  }

  /**
   * Installs what {@link #downloadForNextStart} has downloaded, and ends this process. Returns if
   * there is nothing to install, or if now is not the time. Also returns if the installer does not
   * start, which {@link EngineVersionCheck#checkAtStartup} then tells the player.
   */
  static void installScheduledUpdate(final BooleanSupplier isOpeningFile) {
    try {
      if (!isOpeningFile.getAsBoolean()
          && UpdateChecker.isUpdateScheduled()
          && !EngineVersionCheck.hasLastUpdateFailed()
          && canInstallQuietly()
          && isStillPublished()
          // These come last, as the answers can change in the meantime.
          && !isOpeningFile.getAsBoolean()
          && !OtherTripleAProcesses.isAnyRunning()) {
        install();
      }
    } catch (final RuntimeException e) {
      // TripleA has to open, whatever is wrong with an update.
      log.warn("Could not update", e);
    }
  }

  /**
   * Asks the address that the download came from. A bad release is recalled by deleting it. Without
   * an answer within 5 seconds, false as well.
   */
  private static boolean isStillPublished() {
    final Optional<String> address = ClientSetting.downloadedUpdate.getValue();
    if (address.isEmpty()) {
      return false;
    }
    final int status =
        HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build()
            .sendAsync(
                HttpRequest.newBuilder(URI.create(address.get()))
                    .method("HEAD", HttpRequest.BodyPublishers.noBody())
                    .build(),
                HttpResponse.BodyHandlers.discarding())
            .thenApply(HttpResponse::statusCode)
            .exceptionally(e -> 0)
            .completeOnTimeout(0, 5, TimeUnit.SECONDS)
            .join();
    log.info("{} answers {}", address.get(), status);
    if (status == HttpURLConnection.HTTP_NOT_FOUND) {
      ClientSetting.downloadedUpdate.resetValue();
    }
    return status == HttpURLConnection.HTTP_OK;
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
      // Closing TripleA during a second download would leave half a file to install.
      final boolean isReady =
          (UpdateChecker.isUpdateScheduled()
                  && isNewestDownloaded(updatesUrl)
                  && isStillPublished())
              || runUpdater(
                      updatesUrl,
                      "-splash",
                      I18n.text("setup.EngineUpdater.downloading", newVersion),
                      "-alerts")
                  == 0;
      // The updater itself tells the player if something went wrong.
      if (isReady && isOnlyProcess(parent)) {
        install();
        log.warn("install4j did not start the installer of {}", newVersion);
        SwingComponents.showError(
            parent,
            I18n.text("setup.EngineVersionCheck.title"),
            I18n.text("setup.EngineUpdater.notStarted", UrlConstants.DOWNLOAD_WEBSITE));
      }
    } catch (final IllegalStateException e) {
      // install4j runs only one updater at a time
      SwingComponents.showDialog(
          parent,
          I18n.text("setup.EngineVersionCheck.title"),
          I18n.text("setup.EngineUpdater.alreadyDownloading"));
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

  private static int runUpdater(final String updatesUrl, final String... options) {
    final AtomicInteger exitCode = new AtomicInteger();
    // Not in a process of its own: with '-q', install4j sets up an empty font there on Linux, so
    // the player could not read its windows.
    ApplicationLauncher.launchApplicationInProcess(
        UPDATER_ID,
        Stream.concat(Stream.of("-q", "-VupdatesUrl=" + updatesUrl), Stream.of(options))
            .toArray(String[]::new),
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
    if (exitCode.get() == 0) {
      ClientSetting.downloadedUpdate.setValueAndFlush(System.getProperty(ADDRESS_PROPERTY));
    }
    return exitCode.get();
  }

  /** Ends this process, unless the installer does not start. */
  private static void install() {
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
        List.of(TRIPLEA_OPENED_BY_INSTALLER + "=true"),
        ExitStatus.SUCCESS::exit);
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
