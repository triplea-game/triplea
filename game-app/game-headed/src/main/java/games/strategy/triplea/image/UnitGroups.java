package games.strategy.triplea.image;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.ClientFileSystemHelper;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.attachments.UnitAttachment;
import java.io.File;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NonNls;

/**
 * Sets of unit images that players can use in place of the images that come with a map. Images are
 * laid out as {@code unit-groups/<group>/<player>/<unit type>.png}, either bundled with the game or
 * in the user's TripleA folder. A group does not need to be complete, units without an image keep
 * the map's image.
 */
@UtilityClass
@Slf4j
public class UnitGroups {
  @NonNls private static final String UNIT_GROUPS_FOLDER = "unit-groups";

  // Folders inside a jar can't be listed, so bundled groups are named here.
  private static final List<String> BUNDLED_GROUPS = List.of("Wooden Throwback");

  private static final List<String> UNIT_TYPE_IMAGE_SUFFIXES = List.of("_hit", "_disabled");

  // Japan-only copies of standard units in Pact of Steel 2.
  private static final Map<String, String> UNIT_TYPE_ALIASES =
      Map.of("jp_destroyer", "destroyer", "jp_fighter", "fighter", "jp_transport", "transport");

  public static List<String> getGroupNames() {
    return getGroupNames(getUserGroupsFolder());
  }

  @VisibleForTesting
  static List<String> getGroupNames(final Path userGroupsFolder) {
    final File[] userGroups = userGroupsFolder.toFile().listFiles(File::isDirectory);
    return Stream.concat(
            BUNDLED_GROUPS.stream(),
            Stream.of(userGroups == null ? new File[0] : userGroups).map(File::getName).sorted())
        .distinct()
        .toList();
  }

  public static boolean hasImage(
      final String group, final String playerName, final String unitTypeName) {
    return findImageUrl(group, playerName, unitTypeName).isPresent();
  }

  static Optional<URL> findImageUrl(
      final String group, final String playerName, final String unitTypeName) {
    return findImageUrl(getUserGroupsFolder(), group, playerName, unitTypeName);
  }

  /**
   * Damaged and disabled variants use their own image when there is one (such as battleship_hit),
   * otherwise the base image.
   */
  @VisibleForTesting
  static Optional<URL> findImageUrl(
      final Path userGroupsFolder,
      final String group,
      final String playerName,
      final String unitTypeName) {
    final String suffix =
        UNIT_TYPE_IMAGE_SUFFIXES.stream().filter(unitTypeName::endsWith).findFirst().orElse("");
    final String baseName = unitTypeName.substring(0, unitTypeName.length() - suffix.length());
    final String alias = UNIT_TYPE_ALIASES.getOrDefault(baseName, baseName);
    return Stream.of(baseName + suffix, alias + suffix, baseName, alias)
        .distinct()
        .map(name -> group + "/" + playerName + "/" + name + ".png")
        .flatMap(path -> findImageFile(userGroupsFolder, path).stream())
        .findFirst();
  }

  /**
   * Returns the share of the units on the board, buildings aside, that the group has an image for,
   * so a nation counts by how many units it has. Rounded down, so 100 means nothing is missing, but
   * never down to 0 when the group has any image for the map, so 0 means it has nothing to show.
   * Falls back to counting unit types per nation when the board has no units.
   */
  public static int getSupportedPercent(final String group, final GameData data) {
    return getSupportedPercent(getUserGroupsFolder(), group, data);
  }

  @VisibleForTesting
  static int getSupportedPercent(
      final Path userGroupsFolder, final String group, final GameData data) {
    long onBoard = 0;
    long withImage = 0;
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      for (final Territory territory : data.getMap().getTerritories()) {
        for (final Unit unit : territory.getUnits()) {
          if (!unit.getOwner().isNull() && !isBuilding(unit.getType(), unit.getOwner())) {
            onBoard++;
            if (findImageUrl(
                    userGroupsFolder, group, unit.getOwner().getName(), unit.getType().getName())
                .isPresent()) {
              withImage++;
            }
          }
        }
      }
    }
    if (onBoard > 0) {
      return percent(withImage, onBoard);
    }
    final Map<String, List<String>> pieces = getPieces(data);
    final long total = pieces.values().stream().mapToLong(List::size).sum();
    if (total == 0) {
      return 0;
    }
    final long missing =
        getMissingImages(userGroupsFolder, group, data).values().stream()
            .mapToLong(List::size)
            .sum();
    return percent(total - missing, total);
  }

  private static int percent(final long part, final long total) {
    return part == 0 ? 0 : (int) Math.max(1, part * 100 / total);
  }

  /**
   * Returns, for each nation on the map, the units other than buildings that the group has no image
   * for. Nations with nothing missing are left out.
   */
  public static Map<String, List<String>> getMissingImages(
      final String group, final GameData data) {
    return getMissingImages(getUserGroupsFolder(), group, data);
  }

  @VisibleForTesting
  static Map<String, List<String>> getMissingImages(
      final Path userGroupsFolder, final String group, final GameData data) {
    final Map<String, List<String>> missing = new TreeMap<>();
    getPieces(data)
        .forEach(
            (player, units) -> {
              final List<String> missingUnits =
                  units.stream()
                      .filter(u -> findImageUrl(userGroupsFolder, group, player, u).isEmpty())
                      .sorted()
                      .toList();
              if (!missingUnits.isEmpty()) {
                missing.put(player, missingUnits);
              }
            });
    return missing;
  }

  private static Map<String, List<String>> getPieces(final GameData data) {
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      final List<GamePlayer> players =
          data.getPlayerList().stream().filter(p -> !p.isNull()).toList();
      if (players.isEmpty()) {
        return Map.of();
      }
      final List<String> pieces =
          data.getUnitTypeList().stream()
              .filter(type -> !isBuilding(type, players.get(0)))
              .map(UnitType::getName)
              .toList();
      final Map<String, List<String>> result = new TreeMap<>();
      players.forEach(p -> result.put(p.getName(), pieces));
      return result;
    }
  }

  // Buildings are drawn in the map's style, so a group doesn't need images for them.
  private static boolean isBuilding(final UnitType type, final GamePlayer player) {
    final UnitAttachment ua = type.getUnitAttachment();
    return ua.isInfrastructure()
        || ua.isConstruction()
        || ua.canProduceUnits()
        || ua.getMovement(player) == 0;
  }

  private static Optional<URL> findImageFile(final Path userGroupsFolder, final String path) {
    // File rather than Path, as player names may have characters that Path rejects.
    final File userFile = new File(userGroupsFolder.toFile(), path);
    if (userFile.isFile()) {
      try {
        return Optional.of(userFile.toURI().toURL());
      } catch (final MalformedURLException e) {
        log.warn("Ignoring unit image with invalid path: {}", userFile, e);
      }
    }
    return Optional.ofNullable(
        UnitGroups.class.getClassLoader().getResource(UNIT_GROUPS_FOLDER + "/" + path));
  }

  private static Path getUserGroupsFolder() {
    return ClientFileSystemHelper.getUserRootFolder().resolve(UNIT_GROUPS_FOLDER);
  }
}
