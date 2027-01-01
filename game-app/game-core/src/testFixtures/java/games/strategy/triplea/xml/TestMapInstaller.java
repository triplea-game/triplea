package games.strategy.triplea.xml;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import lombok.experimental.UtilityClass;

/** Installs the XML file of a game as a map, so that a save can point to it. */
@UtilityClass
public final class TestMapInstaller {

  /**
   * Installs a game from the resources of the class path as {@code mapName}, in place of any map
   * that has this name already.
   *
   * @return The installed XML file.
   */
  public static Path installMap(
      final Path mapsFolder, final String mapName, final String xmlResource) throws IOException {
    try (InputStream xml =
        TestMapInstaller.class.getClassLoader().getResourceAsStream(xmlResource)) {
      return installMap(mapsFolder, mapName, xml.readAllBytes());
    }
  }

  /** Like {@link #installMap(Path, String, String)}, for any XML file. */
  public static Path installMap(final Path mapsFolder, final String mapName, final Path xml)
      throws IOException {
    return installMap(mapsFolder, mapName, Files.readAllBytes(xml));
  }

  private static Path installMap(final Path mapsFolder, final String mapName, final byte[] xml)
      throws IOException {
    return installMap(mapsFolder, mapName, "Game of " + mapName, xml);
  }

  /** Like {@link #installMap(Path, String, String)}, for a save that has these names already. */
  public static Path installMap(
      final Path mapsFolder, final String mapName, final String gameName, final byte[] xml)
      throws IOException {
    final Path mapFolder = mapsFolder.resolve(mapName);
    final Path games = Files.createDirectories(mapFolder.resolve("map").resolve("games"));
    Files.writeString(
        mapFolder.resolve("map.yml"),
        """
        map_name: %s
        games:
        - game_name: "%s"
          file_name: game.xml
        """
            .formatted(mapName, gameName));
    return Files.write(games.resolve("game.xml"), xml);
  }
}
