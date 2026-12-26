package games.strategy.engine.framework;

import java.io.IOException;
import lombok.Getter;

/**
 * A save can't be opened because of the installed maps: the save doesn't contain its map, but
 * points to it. The game is built again from both, so a change in the engine matters as well. The
 * message tells the player what is wrong.
 */
@Getter
public final class SavedMapException extends IOException {
  private static final long serialVersionUID = 1L;

  /** What is wrong with the map that the save needs. */
  public enum Problem {
    NOT_INSTALLED,
    OTHER_VERSION,
    /** The map is the same, but this release of the engine gives some fields other values. */
    OTHER_ENGINE
  }

  private final Problem problem;
  private final String mapName;

  private SavedMapException(final Problem problem, final String mapName, final String message) {
    super(message);
    this.problem = problem;
    this.mapName = mapName;
  }

  static SavedMapException notInstalled(final String mapName, final String gameName) {
    return new SavedMapException(
        Problem.NOT_INSTALLED,
        mapName,
        I18n.text("startup.SavedMap.NotInstalled", gameName, mapName));
  }

  static SavedMapException otherVersion(final String mapName) {
    return new SavedMapException(
        Problem.OTHER_VERSION, mapName, I18n.text("startup.SavedMap.OtherVersion", mapName));
  }

  static SavedMapException otherEngine(final String mapName) {
    return new SavedMapException(
        Problem.OTHER_ENGINE, mapName, I18n.text("startup.SavedMap.OtherEngine"));
  }
}
