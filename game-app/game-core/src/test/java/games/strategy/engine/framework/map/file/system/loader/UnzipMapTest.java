package games.strategy.engine.framework.map.file.system.loader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.triplea.io.ZipExtractor.ZipReadException;

class UnzipMapTest extends AbstractClientSettingTestCase {
  @TempDir private Path mapsFolder;
  @TempDir private Path downloadFolder;

  @BeforeEach
  void setUp() {
    ClientSetting.mapFolderOverride.setValue(mapsFolder);
  }

  private Path zipWithFile(final String fileName) throws IOException {
    final Path zip = downloadFolder.resolve("map.zip");
    try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
      out.putNextEntry(new ZipEntry(fileName));
    }
    return zip;
  }

  @Test
  void updateReplacesTheInstalledMap() throws IOException {
    ZippedMapsExtractor.unzipMap(zipWithFile("old.txt"));

    assertThat(ZippedMapsExtractor.unzipMap(zipWithFile("new.txt")))
        .hasValue(mapsFolder.resolve("map"));

    assertThat(mapsFolder.resolve("map")).isDirectoryNotContaining("glob:**old.txt");
    assertThat(mapsFolder.resolve("map/new.txt")).exists();
    assertThat(mapsFolder).isDirectoryNotContaining("glob:**.unzipping");
  }

  @Test
  void badZipKeepsTheInstalledMap() throws IOException {
    ZippedMapsExtractor.unzipMap(zipWithFile("old.txt"));
    final Path errorPage =
        Files.writeString(downloadFolder.resolve("map.zip"), "<html>Not found</html>");

    assertThatThrownBy(() -> ZippedMapsExtractor.unzipMap(errorPage))
        .isInstanceOf(ZipReadException.class);

    assertThat(mapsFolder.resolve("map/old.txt")).exists();
    assertThat(mapsFolder).isDirectoryNotContaining("glob:**.unzipping");
  }

  @Test
  void updateWorksWhenTheInstalledMapCannotBeDeleted() throws IOException {
    ZippedMapsExtractor.unzipMap(zipWithFile("old.txt"));
    final Path lockedFolder = Files.createDirectory(mapsFolder.resolve("map/locked"));
    Files.writeString(lockedFolder.resolve("file.txt"), "");
    lockedFolder.toFile().setWritable(false);

    assertThat(ZippedMapsExtractor.unzipMap(zipWithFile("new.txt")))
        .hasValue(mapsFolder.resolve("map"));

    assertThat(mapsFolder.resolve("map")).isDirectoryNotContaining("glob:**old.txt");
    assertThat(mapsFolder.resolve("map/new.txt")).exists();
  }

  @Test
  void updateWorksWhenAnOldMapThatCannotBeDeletedIsLeftOver() throws IOException {
    ZippedMapsExtractor.unzipMap(zipWithFile("old.txt"));
    final Path lockedFolder =
        Files.createDirectories(mapsFolder.resolve("map.old.unzipping/locked"));
    Files.writeString(lockedFolder.resolve("file.txt"), "");
    lockedFolder.toFile().setWritable(false);

    assertThat(ZippedMapsExtractor.unzipMap(zipWithFile("new.txt")))
        .hasValue(mapsFolder.resolve("map"));

    assertThat(mapsFolder.resolve("map")).isDirectoryNotContaining("glob:**old.txt");
    assertThat(mapsFolder.resolve("map/new.txt")).exists();
  }

  @Test
  void newMapThatCannotBeMovedIsUnzippedIntoPlace() throws IOException {
    final Path missingFolder = mapsFolder.resolve("map.unzipping");

    ZippedMapsExtractor.moveOrUnzip(
        missingFolder, mapsFolder.resolve("map"), zipWithFile("new.txt"));

    assertThat(mapsFolder.resolve("map/new.txt")).exists();
  }

  @Test
  void installedMapIsPutBackWhenTheNewOneCannotBeMoved() throws IOException {
    final Path installedMap = Files.createDirectory(mapsFolder.resolve("map"));
    Files.writeString(installedMap.resolve("old.txt"), "");
    final Path missingFolder = mapsFolder.resolve("map.unzipping");

    assertThatThrownBy(() -> ZippedMapsExtractor.replaceMap(installedMap, missingFolder))
        .isInstanceOf(NoSuchFileException.class);

    assertThat(installedMap.resolve("old.txt")).exists();
  }

  @Test
  void mapThatIsBeingUnzippedIsNotListed() throws IOException {
    final Path folder = Files.createDirectory(mapsFolder.resolve("map.unzipping"));
    Files.writeString(folder.resolve("game.xml"), "");
    Files.writeString(
        folder.resolve("map.yml"),
        """
        map_name: Map
        games:
        - game_name: Game
          file_name: game.xml
        """);

    assertThat(InstalledMapsListing.parseMapFiles(mapsFolder).getSortedGameList()).isEmpty();
    Files.move(folder, mapsFolder.resolve("map"));
    assertThat(InstalledMapsListing.parseMapFiles(mapsFolder).getSortedGameList())
        .containsExactly("Game");
  }
}
