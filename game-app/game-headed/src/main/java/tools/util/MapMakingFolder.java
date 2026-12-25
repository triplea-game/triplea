package tools.util;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.ClientFileSystemHelper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import lombok.experimental.UtilityClass;

/**
 * Folder in which map-making file dialogs open: the folder passed by the tool, else the map folder
 * chosen with "Select Map Folder", else the downloaded maps folder. The working directory is not
 * used as it is usually the install folder.
 */
@UtilityClass
public class MapMakingFolder {
  public static Path get(@Nullable final Path folder) {
    return choose(
        Optional.ofNullable(folder),
        ToolArguments.getPropertyMapFolderPath(),
        ClientFileSystemHelper::getUserMapsFolder);
  }

  @VisibleForTesting
  static Path choose(
      final Optional<Path> folder,
      final Optional<Path> selectedMapFolder,
      final Supplier<Path> downloadedMapsFolder) {
    return Stream.of(folder, selectedMapFolder)
        .flatMap(Optional::stream)
        .filter(Files::isDirectory)
        .findFirst()
        .orElseGet(downloadedMapsFolder);
  }
}
