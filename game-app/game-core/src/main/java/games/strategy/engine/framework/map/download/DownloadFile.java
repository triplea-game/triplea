package games.strategy.engine.framework.map.download;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.framework.map.file.system.loader.ZippedMapsExtractor;
import java.io.File;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collection;
import java.util.Optional;
import java.util.concurrent.Executor;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NonNls;
import org.triplea.http.client.lobby.maps.listing.MapDownloadItem;
import org.triplea.io.FileUtils;
import org.triplea.io.ZipExtractor;
import org.triplea.java.Interruptibles;
import org.triplea.java.ThreadRunner;
import org.triplea.java.collections.CollectionUtils;
import org.triplea.java.function.ThrowingRunnable;
import org.triplea.map.description.file.MapDescriptionYaml;

/**
 * Keeps track of the state for a file download from a URL. This class notifies listeners as
 * appropriate while download state changes.
 */
@Slf4j
final class DownloadFile {
  @VisibleForTesting
  enum DownloadState {
    NOT_STARTED,
    DOWNLOADING,
    CANCELLED,
    DONE,
    FAILED
  }

  private final MapDownloadItem download;
  private final DownloadListener downloadListener;
  private volatile DownloadState state = DownloadState.NOT_STARTED;

  DownloadFile(final MapDownloadItem download, final DownloadListener downloadListener) {
    this.download = download;
    this.downloadListener = downloadListener;
  }

  MapDownloadItem getDownload() {
    return download;
  }

  /**
   * Creates a thread that will download to a target temporary file, and once complete and if the
   * download state is not cancelled, it will then move the completed download temp file to:
   * 'downloadDescription.getInstallLocation()'.
   */
  void startAsyncDownload() {
    startAsyncDownload(ThreadRunner::runInNewThread);
  }

  @VisibleForTesting
  void startAsyncDownload(final Executor executor) {
    state = DownloadState.DOWNLOADING;
    executor.execute(
        () -> {
          boolean isInstalled = false;
          try {
            isInstalled = downloadAndInstall();
          } catch (final ZipExtractor.ZipReadException e) {
            log.warn(
                "The downloaded file of the map {} is damaged and cannot be opened."
                    + " Please download the map again.",
                download.getMapName(),
                e);
          } catch (final ZipExtractor.FileSystemException | FileUtils.FileSystemException e) {
            log.warn(
                "The map {} could not be saved on your computer. Your disk may be full, or TripleA"
                    + " may not be allowed to save files there. Free up some disk space, then"
                    + " download the map again.",
                download.getMapName(),
                e);
          } catch (final RuntimeException e) {
            log.error("Failed to install map: {}", download.getMapName(), e);
          }
          if (state == DownloadState.CANCELLED) {
            return;
          }
          if (isInstalled) {
            state = DownloadState.DONE;
            downloadListener.downloadComplete(download);
          } else {
            state = DownloadState.FAILED;
            downloadListener.downloadFailed(download);
          }
        });
  }

  /** Returns whether the map is now installed. It is not if the download failed or is cancelled. */
  private boolean downloadAndInstall() {
    if (state == DownloadState.CANCELLED) {
      return false;
    }

    @NonNls final String fileNameToWrite = normalizeMapName(download.getMapName()) + ".zip";

    final Path targetTempFileToDownloadTo = FileUtils.newTempFolder().resolve(fileNameToWrite);

    final FileSizeWatcher watcher =
        new FileSizeWatcher(
            targetTempFileToDownloadTo,
            bytesReceived -> downloadListener.downloadUpdated(download, bytesReceived));

    try {
      DownloadConfiguration.contentReader()
          .downloadToFile(download.getDownloadUrl(), targetTempFileToDownloadTo);
    } catch (final IOException e) {
      log.warn(
          "The map {} could not be downloaded. Check that your internet connection works and that"
              + " your disk is not full, then try again. If it still fails, the website that hosts"
              + " the map may have a problem: try again later.",
          download.getMapName(),
          e);
      return false;
    } finally {
      watcher.stop();
    }

    return state != DownloadState.CANCELLED && install(targetTempFileToDownloadTo);
  }

  /** Extracts the map, and generates a 'map.yml' file if it does not have one. */
  private static boolean install(final Path mapZip) {
    final Optional<Path> installedMap = ZippedMapsExtractor.unzipMap(mapZip);
    if (installedMap.isEmpty() || moveUpSubfolderFilesHasErrors(installedMap.get())) {
      return false;
    }
    if (MapDescriptionYaml.fromMap(installedMap.get()).isEmpty()) {
      MapDescriptionYaml.generateForMap(installedMap.get());
    }
    return true;
  }

  /**
   * If {@code installedMap} has only one unique subfolder, this subfolder level is remove, i.e.,
   * all files are moved up and the subfolder is deleted.
   *
   * @param installedMap target of unzip action
   * @return whether there has been an error on moving the subfolder files or deleting the empty
   *     subfolder afterward
   */
  @VisibleForTesting
  static boolean moveUpSubfolderFilesHasErrors(Path installedMap) {
    final Collection<Path> extractedFiles = FileUtils.listFiles(installedMap);
    if (extractedFiles.size() == 1 && Files.isDirectory(CollectionUtils.getAny(extractedFiles))) {
      // unzipped file contains a single folder that contains all the map files
      final Path uniqueSubFolder = CollectionUtils.getAny(extractedFiles);
      final Path nestedFolder = uniqueSubFolder.resolve(uniqueSubFolder.getFileName());
      try {
        if (Files.isDirectory(nestedFolder)) {
          // moving it up would collide with the folder it is in, so merge it into that folder first
          for (Path nestedFile : FileUtils.listFiles(nestedFolder)) {
            retryOnAccessDenied(
                () -> Files.move(nestedFile, uniqueSubFolder.resolve(nestedFile.getFileName())));
          }
          Files.delete(nestedFolder);
        }
        for (Path containedFile : FileUtils.listFiles(uniqueSubFolder)) {
          final Path levelUpFilePath =
              Paths.get(installedMap.toString() + File.separator + containedFile.getFileName());
          retryOnAccessDenied(() -> Files.move(containedFile, levelUpFilePath));
        }
        Files.delete(uniqueSubFolder);
      } catch (final IOException e) {
        log.warn(
            "The map was downloaded, but its files could not be moved within the folder {}."
                + " Another program, such as a virus scanner, may be using them, or TripleA may not"
                + " be allowed to change that folder. Close other programs, then download the map"
                + " again.",
            installedMap,
            e);
        return true;
      }
    }
    return false;
  }

  /**
   * Runs the file operation again for up to two seconds while access is denied: on Windows, another
   * process that has a file open, eg: a virus scanner, blocks moving the folder that contains it.
   */
  @VisibleForTesting
  static void retryOnAccessDenied(final ThrowingRunnable<IOException> fileOperation)
      throws IOException {
    for (int retriesLeft = 4; retriesLeft > 0; retriesLeft--) {
      try {
        fileOperation.run();
        return;
      } catch (final AccessDeniedException e) {
        Interruptibles.sleep(500);
      }
    }
    fileOperation.run();
  }

  /**
   * Strips invalid and dangerous file system characters from a map name. The map name is used to
   * create a folder, we would not want a map named something like "/bin/bash" or "c:\\"
   */
  @VisibleForTesting
  static String normalizeMapName(final String mapName) {
    return mapName
        .replace(" ", "_")
        .replaceAll("[&;:.,/]", "")
        .replace("\\", "")
        .replace("|", "")
        .replace("]", "")
        .replace("[", "")
        .replace("*", "")
        .replace("\"", "");
  }

  @VisibleForTesting
  DownloadState getDownloadState() {
    return state;
  }

  void cancelDownload() {
    if (!isDone()) {
      state = DownloadState.CANCELLED;
    }
  }

  boolean isDone() {
    return state == DownloadState.CANCELLED
        || state == DownloadState.DONE
        || state == DownloadState.FAILED;
  }
}
