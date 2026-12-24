package tools.util;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.ClientFileSystemHelper;
import games.strategy.triplea.settings.ClientSetting;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import lombok.experimental.UtilityClass;

/**
 * Folder in which map-making file dialogs open: the map folder passed by the tool, else the folder
 * last chosen in one, else the downloaded maps folder. The tool's folder comes first so a save does
 * not overwrite a file in another map's folder. The working directory is not used as it is usually
 * the install folder.
 */
@UtilityClass
public class MapMakingFolder {
  public static Path get(@Nullable final Path mapFolder) {
    return choose(
        Optional.ofNullable(mapFolder),
        ClientSetting.lastMapMakingFolderPath.getValue(),
        ClientFileSystemHelper::getUserMapsFolder);
  }

  /** Remembers {@code chosen} if it is a folder, else the folder containing it. */
  public static void remember(final Path chosen) {
    folderOf(chosen).ifPresent(ClientSetting.lastMapMakingFolderPath::setValueAndFlush);
  }

  @VisibleForTesting
  static Path choose(
      final Optional<Path> mapFolder,
      final Optional<Path> remembered,
      final Supplier<Path> downloadedMapsFolder) {
    return Stream.of(mapFolder, remembered)
        .flatMap(Optional::stream)
        .filter(Files::isDirectory)
        .findFirst()
        .orElseGet(downloadedMapsFolder);
  }

  @VisibleForTesting
  static Optional<Path> folderOf(final Path chosen) {
    final Path absolute = chosen.toAbsolutePath();
    return Files.isDirectory(absolute)
        ? Optional.of(absolute)
        : Optional.ofNullable(absolute.getParent());
  }
}
