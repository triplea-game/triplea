package games.strategy.triplea.settings;

import static games.strategy.triplea.settings.SelectionComponentFactory.colorButtons;
import static games.strategy.triplea.settings.SelectionComponentFactory.folderPath;
import static games.strategy.triplea.settings.SelectionComponentFactory.intValueRange;
import static games.strategy.triplea.settings.SelectionComponentFactory.proxySettings;
import static games.strategy.triplea.settings.SelectionComponentFactory.relationshipColors;
import static games.strategy.triplea.settings.SelectionComponentFactory.selectionBox;
import static games.strategy.triplea.settings.SelectionComponentFactory.toggle;
import static games.strategy.triplea.settings.SelectionComponentFactory.toggles;
import static games.strategy.triplea.settings.SelectionComponentFactory.withNote;

import com.google.common.collect.ImmutableMap;
import games.strategy.engine.framework.lookandfeel.LookAndFeel;
import games.strategy.triplea.UrlConstants;
import games.strategy.triplea.image.MapImage;
import games.strategy.triplea.image.TileImageFactory;
import games.strategy.triplea.settings.lobby.LobbySelectionViewFactory;
import games.strategy.triplea.ui.UiContext;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.JComponent;
import javax.swing.UIManager;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.triplea.sound.SoundOptions;
import org.triplea.sound.SoundPath;

/**
 * The rows of the settings window: each binds one or more {@link GameSetting}s to a control. A new
 * element shows up in the window by itself, in its section and in the order given here. Not all
 * settings have a row.
 *
 * <p>The controls come from {@code SelectionComponentFactory}.
 */
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Getter(AccessLevel.PACKAGE)
enum ClientSettingSwingUiBinding {
  UNIT_FLAGS(
      SettingsSection.MAP_DISPLAY,
      "Flags on units",
      "Shows who owns each unit. Also in the View menu.",
      () ->
          selectionBox(
              ClientSetting.unitFlagDrawMode,
              UnitFlagDrawMode.class,
              List.of(UnitFlagDrawMode.values()),
              Optional::of,
              Function.identity(),
              ClientSettingSwingUiBinding::toDisplayString)),

  MAP_DETAILS(
      SettingsSection.MAP_DISPLAY,
      "Map details",
      "The terrain drawn over the territory colors, on maps that have it.",
      () -> toggle(TileImageFactory.showReliefImages)),

  MAP_BLENDS(
      SettingsSection.MAP_DISPLAY,
      "Blend map details",
      "Mixes the map details with the territory colors. Needs map details to be on.",
      () -> toggle(TileImageFactory.showMapBlends)),

  TERRITORY_EFFECTS(
      SettingsSection.MAP_DISPLAY,
      "Territory effects",
      "Marks territories with special terrain, on maps that have it.",
      () -> toggle(ClientSetting.showTerritoryEffects)),

  MAP_FONT_SIZE(
      SettingsSection.MAP_DISPLAY,
      "Size of the text on the map",
      "For names, unit counts and damage.",
      () -> intValueRange(MapImage.fontSize, 0, 60, "")),

  MAP_TEXT_COLORS(
      SettingsSection.MAP_DISPLAY,
      "Colors of the text on the map",
      "Click a color to change it.",
      () ->
          colorButtons(
              ImmutableMap.<String, GameSetting<Integer>>builder()
                  .put("Names and PUs", MapImage.territoryTextColor)
                  .put("Unit count", MapImage.unitCountColor)
                  .put("Unit count outline", MapImage.unitCountOutline)
                  .put("Factory damage", MapImage.factoryDamageColor)
                  .put("Factory damage outline", MapImage.factoryDamageOutline)
                  .put("Unit damage", MapImage.hitDamageColor)
                  .put("Unit damage outline", MapImage.hitDamageOutline)
                  .build())),

  LOCK_MAP(
      SettingsSection.MAP_MOVEMENT,
      "Lock map",
      "Stops the map from moving to battles, capitals and the next unit. Also in the View menu.",
      () -> toggle(ClientSetting.lockMap)),

  MAP_EDGE_SCROLL_SPEED(
      SettingsSection.MAP_MOVEMENT,
      "Scroll speed at the map edge",
      "How far the map moves per step while the mouse is close to its edge.",
      () -> intValueRange(ClientSetting.mapEdgeScrollSpeed, 0, 300, "pixels")),

  MAP_EDGE_SCROLL_ZONE_SIZE(
      SettingsSection.MAP_MOVEMENT,
      "Edge size",
      "How close to the edge the mouse has to be before the map scrolls.",
      () -> intValueRange(ClientSetting.mapEdgeScrollZoneSize, 0, 300, "pixels")),

  ARROW_KEY_SCROLL_SPEED(
      SettingsSection.MAP_MOVEMENT,
      "Scroll speed of the arrow keys",
      "How far the map moves per step while you hold an arrow key.",
      () -> intValueRange(ClientSetting.arrowKeyScrollSpeed, 0, 500, "pixels")),

  WHEEL_SCROLL_AMOUNT(
      SettingsSection.MAP_MOVEMENT,
      "Scroll speed of the mouse wheel",
      "How far the map moves per click of the wheel.",
      () -> intValueRange(ClientSetting.wheelScrollAmount, 10, 300, "pixels")),

  MAP_ZOOM_FACTOR(
      SettingsSection.MAP_MOVEMENT,
      "Zoom step",
      "How much the map zooms per click of the mouse wheel or press of a zoom key.",
      () -> intValueRange(ClientSetting.mapZoomFactor, 1, 100, "%")),

  UNITS_IN_STATUS_BAR(
      SettingsSection.STATUS_BAR,
      "Units in the status bar",
      "Shows the units in the territory under the mouse.",
      () -> toggle(ClientSetting.showUnitsInStatusBar)),

  ZOOM_IN_STATUS_BAR(
      SettingsSection.STATUS_BAR,
      "Zoom in the status bar",
      "Shows how far the map is zoomed in.",
      () -> toggle(ClientSetting.showZoomInStatusBar)),

  AA_FLYOVER_WARNING(
      SettingsSection.MOVING_UNITS,
      "Warn about AA fire",
      "Asks before you move units through territories where AA guns will fire at them.",
      () -> toggle(ClientSetting.showAaFlyoverWarning)),

  POTENTIAL_SCRAMBLE_WARNING(
      SettingsSection.MOVING_UNITS,
      "Warn about scrambling",
      "Asks before you attack a territory that enemy planes can scramble to.",
      () -> toggle(ClientSetting.showPotentialScrambleWarning)),

  NOTIFY_ALL_UNITS_MOVED(
      SettingsSection.MOVING_UNITS,
      "Tell me when all units have moved",
      "Shows a message when you step to the next unit and none is left.",
      () -> toggle(ClientSetting.notifyAllUnitsMoved)),

  UNIT_SCROLLER_HIGHLIGHT_TERRITORY(
      SettingsSection.MOVING_UNITS,
      "Highlight the territory of the next unit",
      "Highlights the territory when you step through units that can still move.",
      () -> toggle(ClientSetting.unitScrollerHighlightTerritory)),

  AI_MOVE_PAUSE_DURATION(
      SettingsSection.MOVING_UNITS,
      "Pause between AI moves",
      "Gives you time to see what the AI moves.",
      () -> intValueRange(ClientSetting.aiMovePauseDuration, 0, 3000, "ms")),

  BRING_BATTLE_WINDOW_TO_FRONT(
      SettingsSection.BATTLES,
      "Bring the battle window to the front",
      "When a battle starts, jump in front of whatever you're doing.",
      () -> toggle(ClientSetting.bringBattleWindowToFront)),

  SHOW_BATTLES_WHEN_OBSERVING(
      SettingsSection.BATTLES,
      "Show battles you're not in",
      "Opens the battle window when other players or AIs fight each other.",
      () -> toggle(ClientSetting.showBattlesWhenObserving)),

  CONFIRM_DEFENSIVE_ROLLS(
      SettingsSection.BATTLES,
      "Wait for my click after casualties",
      "Off: the battle moves on by itself after 1.5 seconds.",
      () -> toggle(ClientSetting.confirmDefensiveRolls)),

  CONFIRM_ENEMY_CASUALTIES(
      SettingsSection.BATTLES,
      "Pause on enemy casualties too",
      "Off: only your own casualties pause the battle.",
      () -> toggle(ClientSetting.confirmEnemyCasualties)),

  SHOW_BATTLE_TUV(
      SettingsSection.BATTLES,
      "Show TUV",
      "Total unit value each side has left and lost. Takes effect with the next battle.",
      () -> toggle(ClientSetting.showBattleTuv)),

  AI_COMBAT_STEP_PAUSE_DURATION(
      SettingsSection.BATTLES,
      "Pause between AI battle steps",
      "Gives you time to follow the battles an AI fights.",
      () -> intValueRange(ClientSetting.aiCombatStepPauseDuration, 0, 3000, "ms")),

  BATTLE_CALC_SIMULATION_COUNT_DICE(
      SettingsSection.BATTLE_CALCULATOR,
      "Simulations in dice games",
      "How many battles the calculator plays through. More take longer and are more exact.",
      () -> intValueRange(ClientSetting.battleCalcSimulationCountDice, 10, 100_000, "")),

  BATTLE_CALC_SIMULATION_COUNT_LOW_LUCK(
      SettingsSection.BATTLE_CALCULATOR,
      "Simulations in low luck games",
      "The same for games that are played with low luck.",
      () -> intValueRange(ClientSetting.battleCalcSimulationCountLowLuck, 10, 100_000, "")),

  CHAT_TIMES(
      SettingsSection.CHAT,
      "Show the time of messages",
      "Applies to new messages, in games and in the lobby.",
      () -> toggle(ClientSetting.showChatTimeSettings)),

  CHAT_MESSAGE_SOUND(
      SettingsSection.CHAT,
      "Sound for new messages",
      "",
      () -> toggle(SoundOptions.forClip(SoundPath.CLIP_CHAT_MESSAGE))),

  CHAT_JOIN_SOUND(
      SettingsSection.CHAT,
      "Sound when a player joins",
      "",
      () -> toggle(SoundOptions.forClip(SoundPath.CLIP_CHAT_JOIN_GAME))),

  CHAT_SLAP_SOUND(
      SettingsSection.CHAT,
      "Sound for slaps",
      "",
      () -> toggle(SoundOptions.forClip(SoundPath.CLIP_CHAT_SLAP))),

  END_OF_TURN_REPORT(
      SettingsSection.TURN_REPORTS,
      "Income summary",
      "Shows what a player collected when their turn ends.",
      () -> toggle(UiContext.showEndOfTurnReport)),

  TRIGGERED_NOTIFICATIONS(
      SettingsSection.TURN_REPORTS,
      "Messages from the map",
      "Shows the events a map announces, eg: a new alliance.",
      () -> toggle(UiContext.showTriggeredNotifications)),

  TRIGGER_CHANCE_SUCCESSFUL(
      SettingsSection.TURN_REPORTS,
      "Event rolls that succeed",
      "Some map events depend on a dice roll. Shows the rolls that made one happen.",
      () -> toggle(UiContext.showTriggerChanceSuccessful)),

  TRIGGER_CHANCE_FAILURE(
      SettingsSection.TURN_REPORTS,
      "Event rolls that fail",
      "Shows the rolls after which nothing happened.",
      () -> toggle(UiContext.showTriggerChanceFailure)),

  LOOK_AND_FEEL(
      SettingsSection.APPEARANCE,
      "Theme",
      "The look of all windows, light or dark.",
      ClientSettingSwingUiBinding::newLookAndFeelBox),

  UI_SCALE_PERCENT(
      SettingsSection.APPEARANCE,
      "Size of text and controls",
      "Makes everything but the map larger or smaller.",
      () -> intValueRange(ClientSetting.uiScalePercent, 75, 250, "%")),

  RELATIONSHIP_COLOR_SCHEME(
      SettingsSection.APPEARANCE,
      "Relationship colors",
      "War, allied and neutral in the politics panel and the status bar. Color blind friendly uses"
          + " orange and blue; Custom lets you pick each color.",
      () ->
          relationshipColors(
              ClientSetting.relationshipColorScheme,
              ClientSetting.customWarColor,
              ClientSetting.customAlliedColor,
              ClientSetting.customNeutralColor)),

  SOUND_ENABLED(
      SettingsSection.SOUND,
      "Play sounds",
      "Turns all sounds on or off. Also in the Game menu.",
      () -> toggle(ClientSetting.soundEnabled)),

  GAME_SOUNDS(
      SettingsSection.SOUND,
      "Sounds to play",
      "The chat's sounds are on the Chat page.",
      () -> toggles(SoundOptions.getGameSoundsByTitle())),

  TRIPLEA_FORUM_SETTINGS(
      SettingsSection.FORUM_AND_EMAIL,
      "TripleA forum",
      "Your account for posting the turns of play by forum games.",
      () ->
          SelectionComponentFactory.forumPosterSettings(
              UrlConstants.TRIPLEA_FORUM,
              ClientSetting.tripleaForumUserId,
              ClientSetting.tripleaForumUsername,
              ClientSetting.tripleaForumToken)),

  AXIS_AND_ALLIES_FORUM_SETTINGS(
      SettingsSection.FORUM_AND_EMAIL,
      "Axis & Allies forum",
      "Your account for posting the turns of play by forum games.",
      () ->
          SelectionComponentFactory.forumPosterSettings(
              UrlConstants.AXIS_AND_ALLIES_FORUM,
              ClientSetting.aaForumUserId,
              ClientSetting.aaForumUsername,
              ClientSetting.aaForumToken)),

  EMAIL_SETTINGS(
      SettingsSection.FORUM_AND_EMAIL,
      "Email",
      "The mail server that sends the turns of play by email games.",
      () ->
          SelectionComponentFactory.emailSettings(
              ClientSetting.emailServerHost,
              ClientSetting.emailServerPort,
              ClientSetting.emailServerSecurity,
              ClientSetting.emailUsername,
              ClientSetting.emailPassword)),

  SAVE_GAMES_FOLDER_PATH(
      SettingsSection.FOLDERS,
      "Saved games",
      "Where games are saved unless you pick another folder.",
      () -> folderPath(ClientSetting.saveGamesFolderPath)),

  USER_MAPS_FOLDER_PATH(
      SettingsSection.FOLDERS,
      "Maps",
      "Where maps are downloaded to and looked for.",
      () -> folderPath(ClientSetting.mapFolderOverride)),

  PROXY_CHOICE(
      SettingsSection.NETWORK,
      "Proxy",
      "Only affects play by forum games, dice servers and map downloads.",
      () ->
          proxySettings(
              ClientSetting.proxyChoice, ClientSetting.proxyHost, ClientSetting.proxyPort)),

  SERVER_START_GAME_SYNC_WAIT_TIME(
      SettingsSection.NETWORK,
      "Wait for players when a game starts",
      "How long a game you host waits until every player has loaded it.",
      () -> intValueRange(ClientSetting.serverStartGameSyncWaitTime, 120, 1500, "seconds")),

  SERVER_OBSERVER_JOIN_WAIT_TIME(
      SettingsSection.NETWORK,
      "Wait for observers who join",
      "How long a game you host waits until an observer has loaded it.",
      () -> intValueRange(ClientSetting.serverObserverJoinWaitTime, 60, 1500, "seconds")),

  SHOW_BETA_FEATURES(
      SettingsSection.BETA,
      "Show beta features",
      "Features that are still being built and may not work yet. Restart TripleA to see them all.",
      () -> toggle(ClientSetting.showBetaFeatures)),

  USE_BOUNDED_CONTEXT_BATTLE_CALC(
      SettingsSection.BETA,
      "New battle calculator",
      "Takes effect when you next open the calculator, and for AIs from their next step.",
      () -> toggle(ClientSetting.useBoundedContextBattleCalc)),

  USE_WEBSOCKET_TRANSPORT(
      SettingsSection.BETA,
      "Network games over websockets",
      "Goes through a relay that the host runs. Every player in the game needs the same choice."
          + " Lobby games and game passwords don't work yet; anyone who can reach the host can"
          + " join.",
      () -> toggle(ClientSetting.useWebsocketTransport)),

  USE_INSTALL4J_UPDATER(
      SettingsSection.BETA,
      "Install updates from inside TripleA",
      "Downloads and installs a new version for you, instead of opening the download page. Not for"
          + " the zip version. To try it, use 'Check for Updates' on the start screen.",
      () -> toggle(ClientSetting.useInstall4jUpdater)),

  UPDATE_TO_EVERY_BUILD(
      SettingsSection.BETA,
      "Get every new build",
      "Offers each new build of TripleA when it starts, often several a day. Off: only the updates"
          + " that every player should have are offered.",
      () -> toggle(ClientSetting.updateToEveryBuild)),

  SHOW_SERIALIZE_FEATURES(
      SettingsSection.BETA,
      "New serialization",
      "Can break saved games and network games. Every player in the game needs the same choice."
          + " Restart TripleA after changing it.",
      () -> toggle(ClientSetting.showSerializeFeatures)),

  LOBBY_URI_OVERRIDE(SettingsSection.TEST_SERVERS, "Lobby", "", LobbySelectionViewFactory::build),

  DICE_ROLLER_URI(
      SettingsSection.TEST_SERVERS,
      "Dice server",
      "Rolls the dice of play by email and play by forum games.",
      SelectionComponentFactory::diceRollerOverrideSelection);

  private final SettingsSection section;
  private final String title;

  /** One or two sentences on what the title leaves open, or blank. */
  private final String description;

  @Getter(AccessLevel.NONE)
  private final Supplier<SelectionComponent<JComponent>> componentFactory;

  SelectionComponent<JComponent> newSelectionComponent() {
    return componentFactory.get();
  }

  private static String toDisplayString(final UnitFlagDrawMode mode) {
    return switch (mode) {
      case NONE -> "Off";
      case SMALL_FLAG -> "Small";
      case LARGE_FLAG -> "Large";
    };
  }

  private static SelectionComponent<JComponent> newLookAndFeelBox() {
    final Collection<UIManager.LookAndFeelInfo> lookAndFeels =
        LookAndFeel.getAvailableLookAndFeels();
    return withNote(
        selectionBox(
            ClientSetting.lookAndFeel,
            UIManager.LookAndFeelInfo.class,
            lookAndFeels,
            className ->
                lookAndFeels.stream()
                    .filter(lookAndFeel -> lookAndFeel.getClassName().equals(className))
                    .findAny(),
            UIManager.LookAndFeelInfo::getClassName,
            UIManager.LookAndFeelInfo::getName),
        "Restart TripleA; until then the new theme can cause problems.");
  }
}
