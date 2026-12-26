package games.strategy.engine.framework.startup.ui;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.ClientFileSystemHelper;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.properties.IEditableProperty;
import games.strategy.triplea.Constants;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.io.Serializable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import lombok.extern.slf4j.Slf4j;

/**
 * Remembers the options a new game was last played with, one file per game, and loads them the next
 * time the game opens. Only the options that differ from the game's own are stored, so a default
 * the map author changes later still comes through for an option the user never changed.
 *
 * <p>TripleA versions installed side by side share these files, and older ones read a file as a
 * single map of option name to value, so the format has to stay that.
 */
@Slf4j
public class FileBackedGamePropertiesCache {
  // chars illegal on windows (on linux/mac anything that is allowed on windows works fine)
  private static final char[] ILLEGAL_CHARS = {
    0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25,
    26, 27, 28, 29, 30, 31, 34, 42, 58, 60, 62, 63, 92, 124
  };

  /** Which of a game's options are remembered and loaded. */
  public enum Scope {
    /** Every option: the game is played on this computer only. */
    ALL,
    /** No per-player option such as a bid, so one player's handicap never reaches another. */
    SHARED
  }

  private final Path cacheFolder;

  public FileBackedGamePropertiesCache() {
    this(ClientFileSystemHelper.getUserRootFolder().resolve("optionCache"));
  }

  @VisibleForTesting
  public FileBackedGamePropertiesCache(final Path cacheFolder) {
    this.cacheFolder = cacheFolder;
  }

  /**
   * Remembers the options of {@code gameData} that differ from {@code defaults}, the values the
   * game opened with. Outside {@link Scope#ALL} the per-player options remembered before are kept
   * as they were.
   */
  public void rememberOptions(
      final GameData gameData, final Map<String, Object> defaults, final Scope scope) {
    final Map<String, Serializable> remembered = new HashMap<>();
    if (scope == Scope.SHARED) {
      read(gameData, defaults)
          .forEach(
              (name, value) -> {
                if (isPerPlayerOption(gameData, name)) {
                  remembered.put(name, value);
                }
              });
    }
    for (final IEditableProperty<?> property : gameData.getProperties().getEditableProperties()) {
      final String name = property.getName();
      if (isInScope(gameData, name, scope)
          && property.getValue() instanceof Serializable value
          && !Objects.equals(value, defaults.get(name))) {
        remembered.put(name, value);
      }
    }
    write(getCacheFile(gameData), remembered);
  }

  /**
   * Applies the remembered options in {@code scope} to {@code gameData}. A value the game no longer
   * accepts, eg: a bid above a new maximum, is skipped.
   */
  public void loadOptionsInto(
      final GameData gameData, final Map<String, Object> defaults, final Scope scope) {
    apply(gameData, read(gameData, defaults), name -> isInScope(gameData, name, scope));
  }

  /** Applies only the remembered per-player options, for a game that turns out to be local. */
  public void loadPerPlayerOptionsInto(
      final GameData gameData, final Map<String, Object> defaults) {
    apply(gameData, read(gameData, defaults), name -> isPerPlayerOption(gameData, name));
  }

  public static Map<String, Object> getPerPlayerOptions(final GameData gameData) {
    final Map<String, Object> options = new HashMap<>();
    for (final IEditableProperty<?> property : gameData.getProperties().getEditableProperties()) {
      if (isPerPlayerOption(gameData, property.getName())) {
        options.put(property.getName(), property.getValue());
      }
    }
    return options;
  }

  /** Sets the per-player options to those in {@code values}, and leaves the others as they are. */
  public static void setPerPlayerOptions(
      final GameData gameData, final Map<String, Object> values) {
    apply(gameData, values, name -> isPerPlayerOption(gameData, name));
  }

  private static boolean isInScope(final GameData gameData, final String name, final Scope scope) {
    return scope == Scope.ALL || !isPerPlayerOption(gameData, name);
  }

  /**
   * Bids are the per-player game options. Income percentage and PU bonus are player properties, not
   * game options, so they are never remembered.
   */
  private static boolean isPerPlayerOption(final GameData gameData, final String name) {
    return gameData.getPlayerList().stream()
        .anyMatch(player -> Constants.getPropertyNameBidFor(player).equals(name));
  }

  @SuppressWarnings("unchecked")
  private static void apply(
      final GameData gameData, final Map<String, ?> values, final Predicate<String> applies) {
    for (final IEditableProperty<?> property : gameData.getProperties().getEditableProperties()) {
      final String name = property.getName();
      if (applies.test(name) && values.containsKey(name)) {
        final Object value = values.get(name);
        if (!((IEditableProperty<Object>) property).setValueIfValid(value)) {
          // info, not warn: a warning shows the user an error dialog
          log.info("Skipped game option '{}': invalid value {}", name, value);
        }
      }
    }
  }

  /**
   * The remembered options that differ from {@code defaults}; empty when there are none. The other
   * options in the file are dropped from it: older versions store every option.
   */
  private Map<String, Serializable> read(
      final GameData gameData, final Map<String, Object> defaults) {
    final Path cache = getCacheFile(gameData);
    if (!Files.exists(cache)) {
      return Map.of();
    }
    try (InputStream is = Files.newInputStream(cache);
        ObjectInputStream in = new ObjectInputStream(is)) {
      if (in.readObject() instanceof Map<?, ?> stored) {
        final Map<String, Serializable> differing = differingFrom(stored, defaults);
        if (differing.size() < stored.size()) {
          write(cache, differing);
        }
        return differing;
      }
      log.info("Ignored remembered game options in an unknown format: {}", cache.toAbsolutePath());
    } catch (final IOException | ClassNotFoundException e) {
      log.error("Failed to load game properties from cache: " + cache.toAbsolutePath(), e);
    }
    return Map.of();
  }

  private static Map<String, Serializable> differingFrom(
      final Map<?, ?> stored, final Map<String, Object> defaults) {
    final Map<String, Serializable> differing = new HashMap<>();
    stored.forEach(
        (name, value) -> {
          if (name instanceof String optionName
              && value instanceof Serializable optionValue
              && !Objects.equals(optionValue, defaults.get(optionName))) {
            differing.put(optionName, optionValue);
          }
        });
    return differing;
  }

  private static void write(final Path cache, final Map<String, Serializable> remembered) {
    try {
      Files.createDirectories(cache.getParent());
      try (OutputStream os = Files.newOutputStream(cache);
          ObjectOutputStream out = new ObjectOutputStream(os)) {
        out.writeObject(new HashMap<>(remembered));
      }
    } catch (final IOException e) {
      log.error("Failed to write game properties to cache: " + cache.toAbsolutePath(), e);
    }
  }

  private Path getCacheFile(final GameData gameData) {
    return cacheFolder.resolve(getFileName(gameData.getGameName()));
  }

  /**
   * Removes any special characters from the file name.
   *
   * @param gameName the name of the game
   * @return the fileName on disk
   */
  private static String getFileName(final String gameName) {
    final StringBuilder sb = new StringBuilder();
    for (int i = 0, charArrayLength = gameName.length(); i < charArrayLength; i++) {
      final char c = gameName.charAt(i);
      if (Arrays.binarySearch(ILLEGAL_CHARS, c) < 0) {
        sb.append(c);
      }
    }
    sb.append(".defaultOptions");
    return sb.toString();
  }
}
