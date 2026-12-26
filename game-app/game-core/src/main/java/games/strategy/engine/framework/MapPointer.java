package games.strategy.engine.framework;

import static com.google.common.base.Preconditions.checkNotNull;

import com.google.gson.JsonObject;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.gameparser.GameParser;
import games.strategy.engine.data.serializer.JsonValues;
import games.strategy.engine.framework.map.file.system.loader.InstalledMapsListing;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Says on which map a game is played, and on which version of it. Only the game's XML file counts
 * for that, so new artwork makes no difference.
 *
 * @param gameXmlSha256 see {@link GameData#getGameXmlSha256}
 */
record MapPointer(String mapName, String gameName, String gameXmlSha256) {

  /** Returns the pointer to the map of {@code data}, whose version must be known. */
  static MapPointer of(final GameData data) {
    return new MapPointer(
        data.getMapName(), data.getGameName(), checkNotNull(data.getGameXmlSha256()));
  }

  JsonObject toJson() {
    final JsonObject json = new JsonObject();
    json.addProperty("mapName", mapName);
    json.addProperty("gameName", gameName);
    json.addProperty("gameXmlSha256", gameXmlSha256);
    return json;
  }

  static MapPointer fromJson(final JsonObject json) {
    return new MapPointer(
        JsonValues.toText(json.get("mapName")),
        JsonValues.toText(json.get("gameName")),
        JsonValues.toText(json.get("gameXmlSha256")));
  }

  /**
   * Returns the XML file of the game in the installed map, of the right version if any folder has
   * that. This is the only check of the version, so whatever else needs the same map on both sides,
   * eg: joining a network game, belongs here too.
   *
   * @throws SavedMapException if the map is not installed, or if it is installed in another version
   *     and that is {@link OtherMapVersion#REFUSED}.
   */
  Path findGameXml(final OtherMapVersion otherMapVersion) throws IOException {
    final List<Path> gameXmls =
        InstalledMapsListing.parseMapFiles().findGameXmlPaths(mapName, gameName);
    if (gameXmls.isEmpty()) {
      throw SavedMapException.notInstalled(mapName, gameName);
    }
    for (final Path gameXml : gameXmls) {
      if (isVersionOf(gameXml)) {
        return gameXml;
      }
    }
    if (otherMapVersion == OtherMapVersion.REFUSED) {
      throw SavedMapException.otherVersion(mapName);
    }
    return gameXmls.getFirst();
  }

  boolean isVersionOf(final Path gameXml) throws IOException {
    return gameXmlSha256.equals(GameParser.sha256(Files.readAllBytes(gameXml)));
  }
}
