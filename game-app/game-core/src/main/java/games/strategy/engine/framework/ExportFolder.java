package games.strategy.engine.framework;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.ClientFileSystemHelper;
import games.strategy.triplea.settings.ClientSetting;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;

/**
 * Folder in which export dialogs open: the folder of the last export, else 'exports' in the user
 * folder. The working directory is not used as it is often the read-only install folder.
 */
@UtilityClass
@Slf4j
public class ExportFolder {
  public static Path get() {
    return existingOrDefault(
        ClientSetting.lastExportFolderPath.getValue(),
        ClientFileSystemHelper.getUserRootFolder().resolve("exports"));
  }

  /** Remembers the folder containing {@code exported}, which may be a file or a folder. */
  public static Path remember(final Path exported) {
    Optional.ofNullable(exported.toAbsolutePath().getParent())
        .ifPresent(ClientSetting.lastExportFolderPath::setValueAndFlush);
    return exported;
  }

  @VisibleForTesting
  static Path existingOrDefault(final Optional<Path> remembered, final Path fallback) {
    if (remembered.isPresent() && Files.isDirectory(remembered.get())) {
      return remembered.get();
    }
    try {
      Files.createDirectories(fallback);
    } catch (final IOException e) {
      log.debug("Could not create export folder {}", fallback, e);
    }
    return fallback;
  }
}
