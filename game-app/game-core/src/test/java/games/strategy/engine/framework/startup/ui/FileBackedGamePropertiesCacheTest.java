package games.strategy.engine.framework.startup.ui;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.properties.BooleanProperty;
import games.strategy.engine.data.properties.IEditableProperty;
import games.strategy.engine.data.properties.NumberProperty;
import games.strategy.engine.framework.startup.ui.FileBackedGamePropertiesCache.Scope;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class FileBackedGamePropertiesCacheTest {
  @TempDir private Path cacheFolder;

  /** A game named "Big World" with one player, Germans, and the given options. */
  private static GameData newGame(final IEditableProperty<?>... options) {
    final GameData gameData = new GameData();
    gameData.setGameName("Big World");
    gameData.getPlayerList().addPlayerId(new GamePlayer("Germans", gameData));
    for (final IEditableProperty<?> option : options) {
      gameData.getProperties().addEditableProperty(option);
    }
    return gameData;
  }

  /** The values the game holds now, as the staging screen records them when the game opens. */
  private static Map<String, Object> defaultsOf(final GameData gameData) {
    final Map<String, Object> defaults = new HashMap<>();
    gameData
        .getProperties()
        .getEditableProperties()
        .forEach(property -> defaults.put(property.getName(), property.getValue()));
    return defaults;
  }

  @Test
  void loadSkipsAValueTheGameNoLongerAcceptsAndAppliesTheOthers() {
    final var cache = new FileBackedGamePropertiesCache(cacheFolder);
    final GameData played =
        newGame(
            new BooleanProperty("Low Luck", null, false),
            new NumberProperty("Germans bid", null, 100, 0, 0));
    final Map<String, Object> playedDefaults = defaultsOf(played);
    played.getProperties().getEditablePropertiesByName().get("Low Luck").validateAndSet(true);
    played.getProperties().getEditablePropertiesByName().get("Germans bid").validateAndSet(50);
    cache.rememberOptions(played, playedDefaults, Scope.ALL);
    // the map author lowered the maximum bid below the remembered one
    final GameData reopened =
        newGame(
            new BooleanProperty("Low Luck", null, false),
            new NumberProperty("Germans bid", null, 10, 0, 0));

    cache.loadOptionsInto(reopened, defaultsOf(reopened), Scope.ALL);

    assertThat(reopened.getProperties().get("Low Luck", false)).isTrue();
    assertThat(reopened.getProperties().get("Germans bid", -1)).isZero();
  }

  @Test
  void aDefaultTheMapAuthorChangesComesThroughForAnOptionTheUserLeftAlone() {
    final var cache = new FileBackedGamePropertiesCache(cacheFolder);
    final GameData played =
        newGame(
            new BooleanProperty("Low Luck", null, false), new BooleanProperty("Tech", null, false));
    final Map<String, Object> playedDefaults = defaultsOf(played);
    played.getProperties().getEditablePropertiesByName().get("Low Luck").validateAndSet(true);
    cache.rememberOptions(played, playedDefaults, Scope.ALL);
    final GameData reopened =
        newGame(
            new BooleanProperty("Low Luck", null, false), new BooleanProperty("Tech", null, true));

    cache.loadOptionsInto(reopened, defaultsOf(reopened), Scope.ALL);

    assertThat(reopened.getProperties().get("Tech", false)).isTrue();
    assertThat(reopened.getProperties().get("Low Luck", false)).isTrue();
  }

  /**
   * The old Make Default button stored every option, including the ones still at the game's
   * default. Reading such a file keeps only the options that differ, so a later default change by
   * the map author is not masked by the old snapshot.
   */
  @Test
  void legacySnapshotKeepsOnlyTheOptionsThatDifferFromTheDefaults() throws IOException {
    try (OutputStream os = Files.newOutputStream(cacheFolder.resolve("Big World.defaultOptions"));
        ObjectOutputStream out = new ObjectOutputStream(os)) {
      out.writeObject(new HashMap<>(Map.of("Low Luck", true, "Tech", false)));
    }
    final var cache = new FileBackedGamePropertiesCache(cacheFolder);
    final GameData firstOpened =
        newGame(
            new BooleanProperty("Low Luck", null, false), new BooleanProperty("Tech", null, false));
    cache.loadOptionsInto(firstOpened, defaultsOf(firstOpened), Scope.ALL);
    final GameData openedAfterMapUpdate =
        newGame(
            new BooleanProperty("Low Luck", null, false), new BooleanProperty("Tech", null, true));

    cache.loadOptionsInto(openedAfterMapUpdate, defaultsOf(openedAfterMapUpdate), Scope.ALL);

    assertThat(firstOpened.getProperties().get("Low Luck", false)).isTrue();
    assertThat(openedAfterMapUpdate.getProperties().get("Low Luck", false)).isTrue();
    assertThat(openedAfterMapUpdate.getProperties().get("Tech", false)).isTrue();
  }

  /** Older versions share the folder and fail on a file that isn't one map of name to value. */
  @Test
  void rememberedOptionsStayReadableByOlderVersions() throws Exception {
    final GameData played = newGame(new BooleanProperty("Low Luck", null, false));
    final Map<String, Object> defaults = defaultsOf(played);
    played.getProperties().getEditablePropertiesByName().get("Low Luck").validateAndSet(true);

    new FileBackedGamePropertiesCache(cacheFolder).rememberOptions(played, defaults, Scope.ALL);

    try (InputStream is = Files.newInputStream(cacheFolder.resolve("Big World.defaultOptions"));
        ObjectInputStream in = new ObjectInputStream(is)) {
      assertThat(in.readObject()).isEqualTo(Map.of("Low Luck", true));
    }
  }

  @Test
  void sharedScopeLoadsSharedOptionsButNotBids() {
    final var cache = new FileBackedGamePropertiesCache(cacheFolder);
    final GameData played =
        newGame(
            new BooleanProperty("Low Luck", null, false),
            new NumberProperty("Germans bid", null, 100, 0, 0));
    final Map<String, Object> playedDefaults = defaultsOf(played);
    played.getProperties().getEditablePropertiesByName().get("Low Luck").validateAndSet(true);
    played.getProperties().getEditablePropertiesByName().get("Germans bid").validateAndSet(5);
    cache.rememberOptions(played, playedDefaults, Scope.ALL);
    final GameData hosted =
        newGame(
            new BooleanProperty("Low Luck", null, false),
            new NumberProperty("Germans bid", null, 100, 0, 0));

    cache.loadOptionsInto(hosted, defaultsOf(hosted), Scope.SHARED);

    assertThat(hosted.getProperties().get("Low Luck", false)).isTrue();
    assertThat(hosted.getProperties().get("Germans bid", -1)).isZero();
  }

  @Test
  void sharedScopeRememberKeepsTheLocalBidInsteadOfWritingItsOwn() {
    final var cache = new FileBackedGamePropertiesCache(cacheFolder);
    final GameData playedLocally = newGame(new NumberProperty("Germans bid", null, 100, 0, 0));
    final Map<String, Object> localDefaults = defaultsOf(playedLocally);
    playedLocally
        .getProperties()
        .getEditablePropertiesByName()
        .get("Germans bid")
        .validateAndSet(5);
    cache.rememberOptions(playedLocally, localDefaults, Scope.ALL);
    final GameData hosted = newGame(new NumberProperty("Germans bid", null, 100, 0, 0));
    final Map<String, Object> hostedDefaults = defaultsOf(hosted);
    hosted.getProperties().getEditablePropertiesByName().get("Germans bid").validateAndSet(9);
    cache.rememberOptions(hosted, hostedDefaults, Scope.SHARED);
    final GameData reopenedLocally = newGame(new NumberProperty("Germans bid", null, 100, 0, 0));

    cache.loadOptionsInto(reopenedLocally, defaultsOf(reopenedLocally), Scope.ALL);

    assertThat(reopenedLocally.getProperties().get("Germans bid", -1)).isEqualTo(5);
  }

  @Test
  void loadPerPlayerOptionsAppliesBidsOnly() {
    final var cache = new FileBackedGamePropertiesCache(cacheFolder);
    final GameData played =
        newGame(
            new BooleanProperty("Low Luck", null, false),
            new NumberProperty("Germans bid", null, 100, 0, 0));
    final Map<String, Object> playedDefaults = defaultsOf(played);
    played.getProperties().getEditablePropertiesByName().get("Low Luck").validateAndSet(true);
    played.getProperties().getEditablePropertiesByName().get("Germans bid").validateAndSet(5);
    cache.rememberOptions(played, playedDefaults, Scope.ALL);
    final GameData reopened =
        newGame(
            new BooleanProperty("Low Luck", null, false),
            new NumberProperty("Germans bid", null, 100, 0, 0));

    cache.loadPerPlayerOptionsInto(reopened, defaultsOf(reopened));

    assertThat(reopened.getProperties().get("Germans bid", -1)).isEqualTo(5);
    assertThat(reopened.getProperties().get("Low Luck", false)).isFalse();
  }

  @Test
  void restorePerPlayerDefaultsResetsBidsOnly() {
    final GameData gameData =
        newGame(
            new BooleanProperty("Low Luck", null, false),
            new NumberProperty("Germans bid", null, 100, 0, 0));
    final Map<String, Object> defaults = defaultsOf(gameData);
    gameData.getProperties().getEditablePropertiesByName().get("Low Luck").validateAndSet(true);
    gameData.getProperties().getEditablePropertiesByName().get("Germans bid").validateAndSet(5);

    FileBackedGamePropertiesCache.restorePerPlayerDefaults(gameData, defaults);

    assertThat(gameData.getProperties().get("Germans bid", -1)).isZero();
    assertThat(gameData.getProperties().get("Low Luck", false)).isTrue();
  }
}
