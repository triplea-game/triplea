package games.strategy.triplea.settings;

import static java.util.function.Predicate.not;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Preconditions;
import games.strategy.engine.ClientFileSystemHelper;
import games.strategy.engine.framework.Language;
import games.strategy.engine.framework.lookandfeel.RelationshipColorScheme;
import games.strategy.engine.framework.system.HttpProxy;
import games.strategy.engine.framework.system.SystemProperties;
import games.strategy.triplea.UrlConstants;
import java.net.URI;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;
import javax.annotation.Nullable;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.triplea.java.ThreadRunner;

/**
 * List of settings that can be adjusted and stored with a Client's OS. On windows this would be the
 * registry, these values survive game re-installs. These values can be made available for edit by
 * adding a corresponding UI binding in {@code ClientSettingUiBinding}. Not all system settings will
 * have UI bindings.
 *
 * <p>Note: After saving values, `ClientSetting.flush()` needs to be called to persist those values.
 *
 * <p>Typical usage: <code><pre>
 * // loading a value
 * String value = ClientSetting.aiMovePauseDuration.getValueOrThrow();
 *
 * // saving value
 * ClientSetting.aiMovePauseDuration.setValue(500);
 * ClientSetting.flush();
 * </pre></code>
 *
 * @param <T> The type of the setting value.
 */
@SuppressWarnings("StaticInitializerReferencesSubClass")
@Slf4j
public abstract class ClientSetting<T> implements GameSetting<T> {
  public static final ClientSetting<Integer> aiMovePauseDuration =
      new IntegerClientSetting("AI_PAUSE_DURATION", 300);
  public static final ClientSetting<Integer> aiCombatStepPauseDuration =
      new IntegerClientSetting("AI_COMBAT_STEP_PAUSE_DURATION", 1000);
  public static final ClientSetting<Integer> arrowKeyScrollSpeed =
      new IntegerClientSetting("ARROW_KEY_SCROLL_SPEED", 70);
  public static final ClientSetting<Integer> battleCalcSimulationCountDice =
      new IntegerClientSetting("BATTLE_CALC_SIMULATION_COUNT_DICE", 200);
  public static final ClientSetting<Integer> battleCalcSimulationCountLowLuck =
      new IntegerClientSetting("BATTLE_CALC_SIMULATION_COUNT_LOW_LUCK", 500);
  public static final ClientSetting<Integer> popupBattleCalcSimulationCount =
      new IntegerClientSetting("POPUP_BATTLE_CALC_SIMULATION_COUNT", 0);
  public static final BooleanClientSetting popupKeepOneAttackingLandUnit =
      new BooleanClientSetting("POPUP_KEEP_ONE_ATTACKING_LAND_UNIT");
  public static final ClientSetting<String> popupAttackerLossOrder =
      new StringClientSetting("POPUP_ATTACKER_LOSS_ORDER", "DEFAULT");
  public static final ClientSetting<String> battleCardFightOptions =
      new StringClientSetting("BATTLE_CARD_FIGHT_OPTIONS");

  /**
   * Selects the engine-free bounded-context odds calculator at construction time: when on, {@code
   * BattleCalculatorFactory} builds the bounded-context implementation instead of the {@code
   * MustFightBattle}-backed one. Off by default so the production path stays the real {@code
   * MustFightBattle}.
   */
  public static final BooleanClientSetting useBoundedContextBattleCalc =
      new BooleanClientSetting("USE_BOUNDED_CONTEXT_BATTLE_CALC");

  public static final ClientSetting<Boolean> confirmDefensiveRolls =
      new BooleanClientSetting("CONFIRM_DEFENSIVE_ROLLS");
  public static final ClientSetting<Boolean> confirmEnemyCasualties =
      new BooleanClientSetting("CONFIRM_ENEMY_CASUALTIES");
  public static final ClientSetting<String> defaultGameName =
      new StringClientSetting("DEFAULT_GAME_NAME_PREF", "Big World : 1942");
  public static final ClientSetting<String> defaultGameUri =
      new StringClientSetting("DEFAULT_GAME_URI_PREF");
  public static final ClientSetting<URI> diceRollerUri =
      new UriClientSetting("DICE_ROLLER_URI", URI.create(UrlConstants.PROD_DICE_SERVER));
  public static final ClientSetting<Integer> fasterArrowKeyScrollMultiplier =
      new IntegerClientSetting("FASTER_ARROW_KEY_SCROLL_MULTIPLIER", 2);
  public static final ClientSetting<Boolean> spaceBarConfirmsCasualties =
      new BooleanClientSetting("SPACE_BAR_CONFIRMS_CASUALTIES", true);
  public static final ClientSetting<Boolean> showAaFlyoverWarning =
      new BooleanClientSetting("SHOW_AA_FLYOVER_WARNING", true);
  public static final ClientSetting<Boolean> showPotentialScrambleWarning =
      new BooleanClientSetting("SHOW_POTENTIAL_SCRAMBLE_WARNING", true);

  /** Last size of the launch window, reused the next time it opens. */
  public static final ClientSetting<Integer> launchWindowWidth =
      new IntegerClientSetting("LAUNCH_WINDOW_WIDTH");

  public static final ClientSetting<Integer> launchWindowHeight =
      new IntegerClientSetting("LAUNCH_WINDOW_HEIGHT");

  /** URI of the lobby, can be toggled in settings to switch to a different lobby. */
  public static final ClientSetting<URI> lobbyUri =
      new UriClientSetting("LOBBY_URI", URI.create(UrlConstants.PROD_LOBBY));

  /** Language of the UI, applied when the game starts. */
  public static final ClientSetting<Language> language =
      new EnumClientSetting<>(Language.class, "LANGUAGE", Language.ENGLISH);

  public static final ClientSetting<char[]> lobbyLoginName =
      new ProtectedStringClientSetting("LOBBY_LOGIN_NAME");
  public static final ClientSetting<char[]> lobbySavedPassword =
      new ProtectedStringClientSetting("LOBBY_LOGIN_SAVED_PASSWORD");
  public static final BooleanClientSetting lockMap = new BooleanClientSetting("LOCK_MAP");
  public static final BooleanClientSetting loginAnonymously =
      new BooleanClientSetting("LOGIN_ANONYMOUSLY", true);

  private static final AtomicReference<String> lookAndFeelDefault = new AtomicReference<>();

  /**
   * Class name of the Swing look-and-feel. It has no default until the UI registers one through
   * {@link #setLookAndFeelDefault(String)}, because the default depends on the installed Swing
   * look-and-feels.
   */
  public static final ClientSetting<String> lookAndFeel =
      new StringClientSetting("LOOK_AND_FEEL_PREF", lookAndFeelDefault::get);

  /**
   * Global UI scale as a percentage of the look-and-feel's default size; 100 leaves the UI
   * untouched. {@code LookAndFeel} translates this into a scaled {@code defaultFont}, from which
   * FlatLaf derives the scale for both fonts and component sizes.
   */
  public static final ClientSetting<Integer> uiScalePercent =
      new IntegerClientSetting("UI_SCALE_PERCENT", 100);

  public static final ClientSetting<Integer> mapEdgeScrollSpeed =
      new IntegerClientSetting("MAP_EDGE_SCROLL_SPEED", 30);
  public static final ClientSetting<Integer> mapEdgeScrollZoneSize =
      new IntegerClientSetting("MAP_EDGE_SCROLL_ZONE_SIZE", 30);
  public static final ClientSetting<Integer> mapZoomFactor =
      new IntegerClientSetting("MAP_ZOOM_FACTOR", 10);
  public static final ClientSetting<Path> lastExportFolderPath =
      new PathClientSetting("LAST_EXPORT_FOLDER_PATH");
  public static final ClientSetting<Path> mapFolderOverride =
      new PathClientSetting("MAP_FOLDER_OVERRIDE");
  public static final ClientSetting<Boolean> notifyAllUnitsMoved =
      new BooleanClientSetting("NOTIFY_ALL_UNITS_MOVED", true);
  public static final ClientSetting<HttpProxy.ProxyChoice> proxyChoice =
      new EnumClientSetting<>(
          HttpProxy.ProxyChoice.class, "PROXY_CHOICE", HttpProxy.ProxyChoice.NONE);
  public static final ClientSetting<String> proxyHost = new StringClientSetting("PROXY_HOST");
  public static final ClientSetting<Integer> proxyPort = new IntegerClientSetting("PROXY_PORT");
  public static final BooleanClientSetting rememberLoginPassword =
      new BooleanClientSetting("REMEMBER_PASSWORD", false);
  public static final BooleanClientSetting rememberEmailPassword =
      new BooleanClientSetting("REMEMBER_EMAIL_PASSWORD", false);
  public static final BooleanClientSetting rememberForumPassword =
      new BooleanClientSetting("REMEMBER_FORUM_PASSWORD", false);
  public static final ClientSetting<Path> saveGamesFolderPath =
      new PathClientSetting(
          "SAVE_GAMES_FOLDER_PATH",
          ClientFileSystemHelper.getUserRootFolder().resolve("savedGames"));
  public static final ClientSetting<Integer> serverObserverJoinWaitTime =
      new IntegerClientSetting("SERVER_OBSERVER_JOIN_WAIT_TIME", 180);
  public static final ClientSetting<Integer> serverStartGameSyncWaitTime =
      new IntegerClientSetting("SERVER_START_GAME_SYNC_WAIT_TIME", 180);
  public static final ClientSetting<Boolean> showBattlesWhenObserving =
      new BooleanClientSetting("SHOW_BATTLES_WHEN_OBSERVING", true);
  public static final ClientSetting<Boolean> showBattlesOnMap =
      new BooleanClientSetting("SHOW_BATTLES_ON_MAP", false);
  public static final ClientSetting<Boolean> playBattlesInARow =
      new BooleanClientSetting("PLAY_BATTLES_IN_A_ROW", false);
  public static final ClientSetting<Boolean> spinBattleDice =
      new BooleanClientSetting("SPIN_BATTLE_DICE", true);
  public static final ClientSetting<Boolean> showBattleBoosts =
      new BooleanClientSetting("SHOW_BATTLE_BOOSTS", true);
  public static final ClientSetting<Boolean> showExpectedHits =
      new BooleanClientSetting("SHOW_EXPECTED_HITS", false);
  public static final ClientSetting<Boolean> battleUnitsInRows =
      new BooleanClientSetting("BATTLE_UNITS_IN_ROWS", true);
  public static final ClientSetting<Integer> battleCardUnitSize =
      new IntegerClientSetting("BATTLE_CARD_UNIT_SIZE", 36);
  public static final ClientSetting<Boolean> showBattleCardDice =
      new BooleanClientSetting("SHOW_BATTLE_CARD_DICE", true);
  public static final ClientSetting<Boolean> showBattleWindowBesideCard =
      new BooleanClientSetting("SHOW_BATTLE_WINDOW_BESIDE_CARD", false);
  public static final ClientSetting<Boolean> stepAcrossBattles =
      new BooleanClientSetting("STEP_ACROSS_BATTLES", false);
  public static final ClientSetting<Boolean> showBattleTuv =
      new BooleanClientSetting("SHOW_BATTLE_TUV", true);
  public static final ClientSetting<Boolean> showBetaFeatures =
      new BooleanClientSetting("SHOW_BETA_FEATURES");
  public static final ClientSetting<Boolean> useWebsocketTransport =
      new BooleanClientSetting("USE_WEBSOCKET_TRANSPORT");

  /**
   * When true, new save files are written in the experimental text (JSONL) format instead of Java
   * serialization. Games sent to other players stay binary. Reading auto-detects the format
   * regardless of this setting, so text and legacy saves always load.
   */
  public static final BooleanClientSetting writeTextSaveFormat =
      new BooleanClientSetting("WRITE_TEXT_SAVE_FORMAT", false);

  public static final ClientSetting<Boolean> showSerializeFeatures =
      new BooleanClientSetting("SHOW_SERIALIZE_FEATURES");
  public static final BooleanClientSetting showChatTimeSettings =
      new BooleanClientSetting("SHOW_CHAT_TIME");
  public static final BooleanClientSetting showCommentLog =
      new BooleanClientSetting("SHOW_COMMENT_LOG");
  public static final BooleanClientSetting soundEnabled =
      new BooleanClientSetting("SOUND_ENABLED", true);

  /**
   * When true, updates are installed from inside TripleA instead of only pointing to the download
   * page. Lets players try this before it becomes the only way, which ends this setting.
   */
  public static final BooleanClientSetting useInstall4jUpdater =
      new BooleanClientSetting("USE_INSTALL4J_UPDATER");

  /** Set while an installer replaces this version. If the next start is still it, that failed. */
  public static final ClientSetting<String> versionBeforeUpdate =
      new StringClientSetting("VERSION_BEFORE_UPDATE");

  /** When false, the engine offers only the updates that every player should have. */
  public static final BooleanClientSetting updateToEveryBuild =
      new BooleanClientSetting("UPDATE_TO_EVERY_BUILD");

  public static final ClientSetting<Long> lastCheckForMapUpdates =
      new LongClientSetting("TRIPLEA_LAST_CHECK_FOR_MAP_UPDATES_EPOCH_MILLI", 0);
  public static final ClientSetting<Boolean> promptToDownloadTutorialMap =
      new BooleanClientSetting("TRIPLEA_PROMPT_TO_DOWNLOAD_TUTORIAL_MAP", true);
  public static final ClientSetting<RelationshipColorScheme> relationshipColorScheme =
      new EnumClientSetting<>(
          RelationshipColorScheme.class,
          "RELATIONSHIP_COLOR_SCHEME",
          RelationshipColorScheme.STANDARD);
  public static final ClientSetting<Integer> customWarColor =
      new IntegerClientSetting(
          "CUSTOM_WAR_COLOR", RelationshipColorScheme.STANDARD.getWar().getRGB());
  public static final ClientSetting<Integer> customAlliedColor =
      new IntegerClientSetting(
          "CUSTOM_ALLIED_COLOR", RelationshipColorScheme.STANDARD.getAllied().getRGB());
  public static final ClientSetting<Integer> customNeutralColor =
      new IntegerClientSetting(
          "CUSTOM_NEUTRAL_COLOR", RelationshipColorScheme.STANDARD.getNeutral().getRGB());
  public static final ClientSetting<UnitFlagDrawMode> unitFlagDrawMode =
      new EnumClientSetting<>(UnitFlagDrawMode.class, "UNIT_FLAG_DRAW_MODE", UnitFlagDrawMode.NONE);
  public static final ClientSetting<Integer> wheelScrollAmount =
      new IntegerClientSetting("WHEEL_SCROLL_AMOUNT", 60);
  public static final ClientSetting<String> playerName =
      new StringClientSetting("PLAYER_NAME", SystemProperties.getUserName());
  public static final ClientSetting<String> loggingVerbosity =
      new StringClientSetting("LOGGING_VERBOSITY", Level.WARNING.getName());
  public static final ClientSetting<String> emailServerHost =
      new StringClientSetting("EMAIL_SERVER_HOST");
  public static final ClientSetting<Integer> emailServerPort =
      new IntegerClientSetting("EMAIL_SERVER_PORT");
  public static final ClientSetting<Boolean> emailServerSecurity =
      new BooleanClientSetting("EMAIL_SERVER_SECURITY", true);
  public static final ClientSetting<char[]> emailUsername =
      new ProtectedStringClientSetting("EMAIL_USERNAME");
  public static final ClientSetting<char[]> emailPassword =
      new ProtectedStringClientSetting("EMAIL_PASSWORD");

  public static final ClientSetting<char[]> tripleaForumUsername =
      new ProtectedStringClientSetting("TRIPLEA_FORUM_USERNAME");
  public static final ClientSetting<Integer> tripleaForumUserId =
      new IntegerClientSetting("TRIPLEA_FORUM_USER_ID");
  public static final ClientSetting<char[]> tripleaForumToken =
      new ProtectedStringClientSetting("TRIPLEA_FORUM_TOKEN");

  public static final ClientSetting<char[]> aaForumUsername =
      new ProtectedStringClientSetting("A&A_FORUM_USERNAME");
  public static final ClientSetting<Integer> aaForumUserId =
      new IntegerClientSetting("A&A_FORUM_USER_ID");
  public static final ClientSetting<char[]> aaForumToken =
      new ProtectedStringClientSetting("A&A_FORUM_TOKEN");

  public static final ClientSetting<Boolean> unitScrollerHighlightTerritory =
      new BooleanClientSetting("UNIT_SCROLLER_HIGHLIGHT_TERRITORY", true);

  public static final ClientSetting<Boolean> unitScrollerCollapsed =
      new BooleanClientSetting("UNIT_SCROLLER_COLLAPSED", false);

  public static final ClientSetting<Boolean> placementsCollapsed =
      new BooleanClientSetting("PLACEMENTS_COLLAPSED", false);

  public static final ClientSetting<String> emailProvider =
      new StringClientSetting("EMAIL_PROVIDER");

  private static final AtomicReference<Preferences> preferencesRef = new AtomicReference<>();

  @Getter(value = AccessLevel.PROTECTED)
  private final Class<T> type;

  private final String name;
  private final Supplier<T> defaultValue;
  private final Collection<Consumer<GameSetting<T>>> listeners = new CopyOnWriteArrayList<>();

  /** Initializes a new instance of {@code ClientSetting} with no default value. */
  protected ClientSetting(final Class<T> type, final String name) {
    this(type, name, () -> null);
  }

  /**
   * Initializes a new instance of {@code ClientSetting} with the specified default value.
   *
   * @param defaultValue The default value or {@code null} if no default value.
   */
  protected ClientSetting(final Class<T> type, final String name, final @Nullable T defaultValue) {
    this(type, name, () -> defaultValue);
  }

  /**
   * Initializes a new instance of {@code ClientSetting} whose default value is looked up on each
   * use.
   *
   * @param defaultValue Supplies the default value, or {@code null} if there is no default value.
   */
  protected ClientSetting(final Class<T> type, final String name, final Supplier<T> defaultValue) {
    Preconditions.checkNotNull(type);
    Preconditions.checkNotNull(name);
    Preconditions.checkNotNull(defaultValue);

    this.type = type;
    this.name = name;
    this.defaultValue = defaultValue;
  }

  /**
   * Initializes the client settings framework.
   *
   * <p>This method must be called before using the client settings framework. Failure to do so may
   * result in an {@code IllegalStateException} being thrown by methods of this class.
   */
  public static void initialize() {
    setPreferences(Preferences.userNodeForPackage(ClientSetting.class));
  }

  /** A method exposing internals for testing purposes. */
  @VisibleForTesting
  public static void resetPreferences() {
    preferencesRef.set(null);
  }

  @Override
  public final void addListener(final Consumer<GameSetting<T>> listener) {
    Preconditions.checkNotNull(listener);
    listeners.add(listener);
  }

  @Override
  public final void removeListener(final Consumer<GameSetting<T>> listener) {
    listeners.remove(listener);
  }

  /** Sets the default of {@link #lookAndFeel}; called by the UI before it reads the setting. */
  public static void setLookAndFeelDefault(final String lookAndFeelClassName) {
    lookAndFeelDefault.set(Preconditions.checkNotNull(lookAndFeelClassName));
  }

  /** Persists all pending client setting changes to the backing store. */
  public static void flush() {
    flush(getPreferences());
  }

  private static void flush(final Preferences preferences) {
    try {
      preferences.flush();
    } catch (final BackingStoreException e) {
      // Logged at warn (not error) because the most common cause is benign and transient:
      // another TripleA process holds the JDK preferences file lock. The user-visible impact
      // is at worst that a setting is not persisted across restarts; logging at error would
      // trigger the in-game error reporter for a condition we cannot fix.
      log.warn("Failed to persist client settings", e);
    }
  }

  private static Preferences getPreferences() {
    return Optional.ofNullable(preferencesRef.get())
        .orElseThrow(
            () ->
                new IllegalStateException(
                    "ClientSetting framework has not been initialized. "
                        + "Did you forget to call ClientSetting#initialize() in production code "
                        + "or ClientSetting#setPreferences() in test code?"));
  }

  @VisibleForTesting
  public static void setPreferences(final Preferences preferences) {
    preferencesRef.set(preferences);
  }

  @Override
  public final boolean isSet() {
    return getValue().isPresent();
  }

  @Override
  public final void setValue(final @Nullable T value) {
    setEncodedValue(
        Optional.ofNullable(value)
            .filter(not(this::isDefaultValue))
            .map(this::encodeValueOrElseCurrent)
            .orElse(null));
  }

  private void setEncodedValue(final @Nullable String encodedValue) {
    if (encodedValue == null) {
      getPreferences().remove(name);
      listeners.forEach(listener -> listener.accept(this));
    } else {
      try {
        getPreferences().put(name, encodedValue);
        listeners.forEach(listener -> listener.accept(this));
      } catch (final IllegalArgumentException e) {
        log.error("Failed to save value", e);
      }
    }
  }

  private boolean isDefaultValue(final T value) {
    return value.equals(defaultValue.get());
  }

  private @Nullable String encodeValueOrElseCurrent(final T value) {
    try {
      return encodeValue(value);
    } catch (final ValueEncodingException e) {
      log.warn(
          String.format("Failed to encode value: '%s' in client setting '%s'", value, name), e);
      return getEncodedCurrentValue().orElse(null);
    }
  }

  private Optional<String> getEncodedCurrentValue() {
    return Optional.ofNullable(getPreferences().get(name, null));
  }

  /**
   * Subclasses must implement to encode a typed value into its equivalent encoded string value.
   *
   * @throws ValueEncodingException If an error occurs while encoding the value.
   */
  protected abstract String encodeValue(T value) throws ValueEncodingException;

  public final void setValueAndFlush(final @Nullable T value) {
    setValue(value);

    // do the flush on a new thread to guarantee we do not block EDT.
    // Flush operations are pretty slow!
    // Store preferences before spawning new thread; tests may call resetPreferences() before it can
    // run.
    final Preferences preferences = getPreferences();
    ThreadRunner.runInNewThread(() -> flush(preferences));
  }

  @Override
  public final Optional<T> getDefaultValue() {
    return Optional.ofNullable(defaultValue.get());
  }

  @Override
  public final Optional<T> getValue() {
    final Optional<String> encodedCurrentValue = getEncodedCurrentValue();
    return encodedCurrentValue.isPresent()
        ? encodedCurrentValue.map(this::decodeValueOrElseDefault)
        : getDefaultValue();
  }

  private @Nullable T decodeValueOrElseDefault(final String encodedValue) {
    try {
      return decodeValue(encodedValue);
    } catch (final ValueEncodingException e) {
      log.info(
          String.format(
              "Failed to decode encoded value: '%s' in client setting '%s'", encodedValue, name),
          e);
      resetValue();
      return getDefaultValue().orElse(null);
    }
  }

  /**
   * Subclasses must implement to decode an encoded string value into its equivalent typed value.
   *
   * @throws ValueEncodingException If an error occurs while decoding the encoded value.
   */
  protected abstract T decodeValue(String encodedValue) throws ValueEncodingException;

  @Override
  public final void resetValue() {
    setValueAndFlush(null);
  }

  @Override
  public final boolean equals(final Object obj) {
    if (obj == this) {
      return true;
    } else if (!(obj instanceof ClientSetting)) {
      return false;
    }

    final ClientSetting<?> other = (ClientSetting<?>) obj;
    return name.equals(other.name);
  }

  @Override
  public final int hashCode() {
    return name.hashCode();
  }

  @Override
  public final String toString() {
    return name;
  }

  /**
   * A checked exception that indicates an error occurred while encoding or decoding a value.
   *
   * @see ClientSetting#encodeValue(Object)
   * @see ClientSetting#decodeValue(String)
   */
  protected static final class ValueEncodingException extends Exception {
    private static final long serialVersionUID = 4073145660051491348L;

    public ValueEncodingException() {}

    public ValueEncodingException(final Throwable cause) {
      super(cause);
    }

    public ValueEncodingException(final String message, final Throwable cause) {
      super(message, cause);
    }
  }
}
