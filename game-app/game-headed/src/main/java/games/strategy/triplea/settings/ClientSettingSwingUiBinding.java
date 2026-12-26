package games.strategy.triplea.settings;

import static games.strategy.triplea.settings.SelectionComponentFactory.booleanRadioButtons;
import static games.strategy.triplea.settings.SelectionComponentFactory.diceRollerOverrideSelection;
import static games.strategy.triplea.settings.SelectionComponentFactory.folderPath;
import static games.strategy.triplea.settings.SelectionComponentFactory.intValueRange;
import static games.strategy.triplea.settings.SelectionComponentFactory.proxySettings;
import static games.strategy.triplea.settings.SelectionComponentFactory.relationshipColors;
import static games.strategy.triplea.settings.SelectionComponentFactory.selectionBox;

import games.strategy.engine.framework.lookandfeel.LookAndFeel;
import games.strategy.triplea.UrlConstants;
import games.strategy.triplea.settings.lobby.LobbySelectionViewFactory;
import java.util.Collection;
import javax.swing.JComponent;
import javax.swing.UIManager;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * Binds a {@code ClientSetting} to a UI component. This is done by adding an enum element. As part
 * of that the corresponding UI component, a {@code SelectionComponent} is specified. This then
 * automatically adds the setting to the settings window.
 *
 * <p>UI component construction is delegated to {@code SelectionComponentFactory}.
 *
 * <p>There is a 1:n between {@code ClientSettingUiBinding} and {@code ClientSetting}, though
 * typically it will be 1:1, and not all {@code ClientSettings} will be available in the UI.
 */
@AllArgsConstructor
enum ClientSettingSwingUiBinding implements GameSettingUiBinding<JComponent> {
  AI_MOVE_PAUSE_DURATION_BINDING(
      "AI Move Pause Duration", SettingType.AI, "Time (in milliseconds) between AI moves") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.aiMovePauseDuration, 0, 3000);
    }
  },

  AI_COMBAT_STEP_PAUSE_DURATION_BINDING(
      "AI Combat Step Pause Duration",
      SettingType.AI,
      "Time (in milliseconds) between AI combat steps") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.aiCombatStepPauseDuration, 0, 3000);
    }
  },

  ARROW_KEY_SCROLL_SPEED_BINDING(
      "Arrow Key Scroll Speed",
      SettingType.MAP_SCROLLING,
      "How fast the map is scrolled (in pixels) when using the arrow keys") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.arrowKeyScrollSpeed, 0, 500);
    }
  },

  MAP_ZOOM_FACTOR_BINDING(
      "Map zoom factor",
      SettingType.MAP_SCROLLING,
      "How fast you zoom in on maps when using the mousewheel or zoom keys") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.mapZoomFactor, 1, 100);
    }
  },

  BATTLE_CALC_SIMULATION_COUNT_DICE_BINDING(
      "Simulation Count (Dice)",
      SettingType.BATTLE_SIMULATOR,
      "Default battle simulation count in dice games") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.battleCalcSimulationCountDice, 10, 100_000);
    }
  },

  BATTLE_CALC_SIMULATION_COUNT_LOW_LUCK_BINDING(
      "Simulation Count (LL)",
      SettingType.BATTLE_SIMULATOR,
      "Default battle simulation count in low luck games") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.battleCalcSimulationCountLowLuck, 10, 100_000);
    }
  },

  POPUP_BATTLE_CALC_SIMULATION_COUNT_BINDING(
      "Popup Battle Calculator",
      SettingType.BATTLE_SIMULATOR,
"""
Simulations for the odds cards shown next to each battle during combat move. The cards are off while this is 0; 200 is quick on most computers. Press the letter O during play to hide or show them.
Win: you destroy all defenders. Capture: you win with a land unit left to take the territory. TUV: the value the defender loses minus the value you lose, on average. Each side's row gives the average units lost and surviving.
The odds assume every ship that may shore bombard does, and that nobody retreats. When troops from one sea zone land in two battles, its ships are shared out battle by battle, so the first may get them all. Click a card for the full battle calculator, or drag it out of the way.""") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.popupBattleCalcSimulationCount, 0, 100_000);
    }
  },

  CONFIRM_DEFENSIVE_ROLLS_BINDING(
      "Confirm defensive rolls",
      SettingType.COMBAT,
      "Whether battle should proceed until you confirm the dice you roll while on defense") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.confirmDefensiveRolls);
    }
  },

  CONFIRM_ENEMY_CASUALTIES_BINDING(
      "Confirm enemy casualties",
      SettingType.COMBAT,
      "Whether battles should proceed only once every player "
          + "has confirmed the casualties selected") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.confirmEnemyCasualties);
    }
  },

  SHOW_BATTLE_TUV_BINDING(
      "Show TUV in battles",
      SettingType.COMBAT,
      "Whether the battle window shows the TUV each side has left and lost, and the TUV swing") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.showBattleTuv);
    }
  },

  DICE_ROLLER_URI("Dice Server URI", SettingType.TESTING, "Dice server for PBEM & PBF games") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return diceRollerOverrideSelection();
    }
  },

  SPACE_BAR_CONFIRMS_CASUALTIES_BINDING(
      "Space bar confirms casualties",
      SettingType.COMBAT,
"""
When set to true casualty confirmation can be accepted by pressing space bar.
When set to false, the confirm casualty button has to always be clicked.""") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.spaceBarConfirmsCasualties);
    }
  },

  SHOW_AA_FLYOVER_WARNING(
      "AA flyover warning",
      SettingType.COMBAT,
      "Warn about AA firing when moving over territories with AA defense") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.showAaFlyoverWarning);
    }
  },

  SHOW_POTENTIAL_SCRAMBLE_WARNING(
      "Scramble warning",
      SettingType.COMBAT,
      "Warn about potential scrambling planes when you attack a territory") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.showPotentialScrambleWarning);
    }
  },

  LOOK_AND_FEEL_PREF_BINDING(
      "Look and Feel",
      SettingType.LOOK_AND_FEEL,
"""
Updates UI theme for TripleA.
WARNING: restart all running TripleA instances after changing this setting to avoid system instability.""") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      final Collection<UIManager.LookAndFeelInfo> lookAndFeels =
          LookAndFeel.getAvailableLookAndFeels();
      return selectionBox(
          ClientSetting.lookAndFeel,
          UIManager.LookAndFeelInfo.class,
          lookAndFeels,
          lookAndFeelClassName ->
              lookAndFeels.stream()
                  .filter(lookAndFeel -> lookAndFeel.getClassName().equals(lookAndFeelClassName))
                  .findAny(),
          UIManager.LookAndFeelInfo::getClassName,
          UIManager.LookAndFeelInfo::getName);
    }
  },

  RELATIONSHIP_COLOR_SCHEME_BINDING(
      "Relationship Colors",
      SettingType.LOOK_AND_FEEL,
"""
War/allied/neutral colors in the politics panel and status bar.
Color blind friendly uses orange/blue; Custom shows a button per color to pick it.""") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return relationshipColors(
          ClientSetting.relationshipColorScheme,
          ClientSetting.customWarColor,
          ClientSetting.customAlliedColor,
          ClientSetting.customNeutralColor);
    }
  },

  UI_SCALE_PERCENT_BINDING(
      "UI Font & Size Scale (%)",
      SettingType.LOOK_AND_FEEL,
      "Scales the whole UI - fonts and component sizes - by this percentage. "
          + "100 is the default size; increase it for larger, more readable text.") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.uiScalePercent, 75, 250);
    }
  },

  MAP_EDGE_SCROLL_SPEED_BINDING(
      "Map Scroll Speed",
      SettingType.MAP_SCROLLING,
      "How fast the map scrolls (in pixels) when the mouse is moved close to the map edge") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.mapEdgeScrollSpeed, 0, 300);
    }
  },

  MAP_EDGE_SCROLL_ZONE_SIZE_BINDING(
      "Scroll Zone Size",
      SettingType.MAP_SCROLLING,
      "How close to the edge of the map (in pixels) the mouse needs "
          + "to be for the map to start scrolling") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.mapEdgeScrollZoneSize, 0, 300);
    }
  },

  NOTIFY_ALL_UNITS_MOVED(
      "Notify When All Units Moved",
      SettingType.GAME,
      "Game will show a pop-up notification message when all units have been moved") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.notifyAllUnitsMoved);
    }
  },

  PROXY_CHOICE(
      "Network Proxy",
      SettingType.NETWORK,
"""
Configure TripleA's Network and Proxy Settings
This only effects Play-By-Forum games, dice servers, and map downloads.""") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return proxySettings(
          ClientSetting.proxyChoice, ClientSetting.proxyHost, ClientSetting.proxyPort);
    }
  },

  SERVER_START_GAME_SYNC_WAIT_TIME_BINDING(
      "Start game timeout",
      SettingType.NETWORK,
      "Maximum time (in seconds) to wait for all clients to sync data on game start") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.serverStartGameSyncWaitTime, 120, 1500);
    }
  },

  SERVER_OBSERVER_JOIN_WAIT_TIME_BINDING(
      "Observer join timeout",
      SettingType.NETWORK,
      "Maximum time (in seconds) for host to wait for clients and observers") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.serverObserverJoinWaitTime, 60, 1500);
    }
  },

  SHOW_BATTLES_WHEN_OBSERVING_BINDING(
      "Show battles as observer",
      SettingType.GAME,
      "Whether to show a battle if you are only observing.") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.showBattlesWhenObserving);
    }
  },

  SHOW_BETA_FEATURES_BINDING(
      "Show Beta Features",
      SettingType.TESTING,
"""
Toggles whether to show 'beta' features. These are game features that are still under development and potentially may not be working yet.
Restart to fully activate""") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.showBetaFeatures);
    }
  },

  SHOW_SERIALIZE_FEATURES_BINDING(
      "Use New Serialization",
      SettingType.TESTING,
"""
Toggles whether to use the new serialization mechanisms. This mechanism is still under development and potentially may break saved games and network games.
All players in the same game must have it set to the same value. Restart to fully activate""") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.showSerializeFeatures);
    }
  },

  USE_BOUNDED_CONTEXT_BATTLE_CALC(
      "Use bounded-context battle calculator (Beta)",
      SettingType.TESTING,
      "Toggles the in-development engine-free battle odds calculator. Off by default; still under "
          + "development. Takes effect the next time the battle calculator is opened, and for AI "
          + "players from their next step.") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.useBoundedContextBattleCalc);
    }
  },

  USE_WEBSOCKET_TRANSPORT(
      "Use Websocket Transport (Beta)",
      SettingType.TESTING,
      "Connects network games over websockets, through a relay that the host runs. Every player in "
          + "the game must have it set to the same value. Not supported yet: lobby games and game "
          + "passwords; anyone who can reach the host can join.") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.useWebsocketTransport);
    }
  },

  USE_INSTALL4J_UPDATER_BINDING(
      "Install Updates From Inside TripleA (Beta)",
      SettingType.TESTING,
      "Downloads and installs a new version for you, instead of opening the download page. Not for "
          + "the zip version. To try it, use 'Check for Updates' on the start screen.") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.useInstall4jUpdater);
    }
  },

  UPDATE_TO_EVERY_BUILD_BINDING(
      "Get Every New Build",
      SettingType.TESTING,
      "Offers each new build of TripleA when it starts, often several a day. When off, only the "
          + "updates that every player should have are offered.") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.updateToEveryBuild);
    }
  },

  LOBBY_URI_OVERRIDE_BINDING("Lobby URI Override", SettingType.TESTING, "Overrides the lobby URI") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return LobbySelectionViewFactory.build();
    }
  },

  SAVE_GAMES_FOLDER_PATH_BINDING(
      "Saved Games Folder",
      SettingType.FOLDER_LOCATIONS,
      "The folder where saved game files will be stored by default") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return folderPath(ClientSetting.saveGamesFolderPath);
    }
  },

  USER_MAPS_FOLDER_PATH_BINDING(
      "Maps Folder",
      SettingType.FOLDER_LOCATIONS,
      "The folder where game engine will download and find map files.") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return folderPath(ClientSetting.mapFolderOverride);
    }
  },

  WHEEL_SCROLL_AMOUNT_BINDING(
      "Mouse Wheel Scroll Speed",
      SettingType.MAP_SCROLLING,
      "How fast the map will scroll (in pixels) when using the mouse wheel") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.wheelScrollAmount, 10, 300);
    }
  },

  EMAIL_SETTINGS(
      "Play by Email Preferences",
      SettingType.PLAY_BY_FORUM_EMAIL,
      "Configure the settings of your preferred email server.") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return SelectionComponentFactory.emailSettings(
          ClientSetting.emailServerHost,
          ClientSetting.emailServerPort,
          ClientSetting.emailServerSecurity,
          ClientSetting.emailUsername,
          ClientSetting.emailPassword);
    }
  },

  TRIPLEA_FORUM_SETTINGS(
      "TripleA Forum Settings",
      SettingType.PLAY_BY_FORUM_EMAIL,
      "Configure the login credentials of the TripleA Forum") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return SelectionComponentFactory.forumPosterSettings(
          UrlConstants.TRIPLEA_FORUM,
          ClientSetting.tripleaForumUserId,
          ClientSetting.tripleaForumUsername,
          ClientSetting.tripleaForumToken);
    }
  },

  AXIS_AND_ALLIES_FORUM_SETTINGS(
      "Axis & Allies Forum Settings",
      SettingType.PLAY_BY_FORUM_EMAIL,
      "Configure the login credentials of the Axis & Allies Forum") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return SelectionComponentFactory.forumPosterSettings(
          UrlConstants.AXIS_AND_ALLIES_FORUM,
          ClientSetting.aaForumUserId,
          ClientSetting.aaForumUsername,
          ClientSetting.aaForumToken);
    }
  },

  UNIT_SCROLLER_HIGHLIGHT_TERRITORY(
      "Highlight Territory on Unit Scroll",
      SettingType.GAME,
      "When scrolling through units, whether to also highlight territory") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.unitScrollerHighlightTerritory);
    }
  };

  @Getter(onMethod_ = {@Override})
  private final String title;

  @Getter(onMethod_ = {@Override})
  private final SettingType type;

  @Getter private final String description;
}
