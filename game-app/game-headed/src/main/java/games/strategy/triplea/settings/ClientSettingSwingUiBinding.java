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
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.Language;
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
enum ClientSettingSwingUiBinding {
  UNIT_FLAGS(
      SettingsSection.MAP_DISPLAY,
      "settings.ClientSettingSwingUiBinding.unitFlags.title",
      "settings.ClientSettingSwingUiBinding.unitFlags.description",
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
      "settings.ClientSettingSwingUiBinding.mapDetails.title",
      "settings.ClientSettingSwingUiBinding.mapDetails.description",
      () -> toggle(TileImageFactory.showReliefImages)),

  MAP_BLENDS(
      SettingsSection.MAP_DISPLAY,
      "settings.ClientSettingSwingUiBinding.mapBlends.title",
      "settings.ClientSettingSwingUiBinding.mapBlends.description",
      () -> toggle(TileImageFactory.showMapBlends)),

  TERRITORY_EFFECTS(
      SettingsSection.MAP_DISPLAY,
      "settings.ClientSettingSwingUiBinding.territoryEffects.title",
      "settings.ClientSettingSwingUiBinding.territoryEffects.description",
      () -> toggle(ClientSetting.showTerritoryEffects)),

  MAP_FONT_SIZE(
      SettingsSection.MAP_DISPLAY,
      "settings.ClientSettingSwingUiBinding.mapFontSize.title",
      "settings.ClientSettingSwingUiBinding.mapFontSize.description",
      () -> intValueRange(MapImage.fontSize, 0, 60, "")),

  MAP_TEXT_COLORS(
      SettingsSection.MAP_DISPLAY,
      "settings.ClientSettingSwingUiBinding.mapTextColors.title",
      "settings.ClientSettingSwingUiBinding.mapTextColors.description",
      () ->
          colorButtons(
              ImmutableMap.<String, GameSetting<Integer>>builder()
                  .put(
                      I18n.text("settings.ClientSettingSwingUiBinding.mapTextColors.names"),
                      MapImage.territoryTextColor)
                  .put(
                      I18n.text("settings.ClientSettingSwingUiBinding.mapTextColors.unitCount"),
                      MapImage.unitCountColor)
                  .put(
                      I18n.text(
                          "settings.ClientSettingSwingUiBinding.mapTextColors.unitCountOutline"),
                      MapImage.unitCountOutline)
                  .put(
                      I18n.text("settings.ClientSettingSwingUiBinding.mapTextColors.factoryDamage"),
                      MapImage.factoryDamageColor)
                  .put(
                      I18n.text(
                          "settings.ClientSettingSwingUiBinding.mapTextColors.factoryDamageOutline"),
                      MapImage.factoryDamageOutline)
                  .put(
                      I18n.text("settings.ClientSettingSwingUiBinding.mapTextColors.unitDamage"),
                      MapImage.hitDamageColor)
                  .put(
                      I18n.text(
                          "settings.ClientSettingSwingUiBinding.mapTextColors.unitDamageOutline"),
                      MapImage.hitDamageOutline)
                  .build())),

  LOCK_MAP(
      SettingsSection.MAP_MOVEMENT,
      "settings.ClientSettingSwingUiBinding.lockMap.title",
      "settings.ClientSettingSwingUiBinding.lockMap.description",
      () -> toggle(ClientSetting.lockMap)),

  MAP_EDGE_SCROLL_SPEED(
      SettingsSection.MAP_MOVEMENT,
      "settings.ClientSettingSwingUiBinding.mapEdgeScrollSpeed.title",
      "settings.ClientSettingSwingUiBinding.mapEdgeScrollSpeed.description",
      () ->
          intValueRange(
              ClientSetting.mapEdgeScrollSpeed,
              0,
              300,
              I18n.text("settings.ClientSettingSwingUiBinding.unit.pixels"))),

  MAP_EDGE_SCROLL_ZONE_SIZE(
      SettingsSection.MAP_MOVEMENT,
      "settings.ClientSettingSwingUiBinding.mapEdgeScrollZoneSize.title",
      "settings.ClientSettingSwingUiBinding.mapEdgeScrollZoneSize.description",
      () ->
          intValueRange(
              ClientSetting.mapEdgeScrollZoneSize,
              0,
              300,
              I18n.text("settings.ClientSettingSwingUiBinding.unit.pixels"))),

  ARROW_KEY_SCROLL_SPEED(
      SettingsSection.MAP_MOVEMENT,
      "settings.ClientSettingSwingUiBinding.arrowKeyScrollSpeed.title",
      "settings.ClientSettingSwingUiBinding.arrowKeyScrollSpeed.description",
      () ->
          intValueRange(
              ClientSetting.arrowKeyScrollSpeed,
              0,
              500,
              I18n.text("settings.ClientSettingSwingUiBinding.unit.pixels"))),

  WHEEL_SCROLL_AMOUNT(
      SettingsSection.MAP_MOVEMENT,
      "settings.ClientSettingSwingUiBinding.wheelScrollAmount.title",
      "settings.ClientSettingSwingUiBinding.wheelScrollAmount.description",
      () ->
          intValueRange(
              ClientSetting.wheelScrollAmount,
              10,
              300,
              I18n.text("settings.ClientSettingSwingUiBinding.unit.pixels"))),

  MAP_ZOOM_FACTOR(
      SettingsSection.MAP_MOVEMENT,
      "settings.ClientSettingSwingUiBinding.mapZoomFactor.title",
      "settings.ClientSettingSwingUiBinding.mapZoomFactor.description",
      () -> intValueRange(ClientSetting.mapZoomFactor, 1, 100, "%")),

  UNITS_IN_STATUS_BAR(
      SettingsSection.STATUS_BAR,
      "settings.ClientSettingSwingUiBinding.unitsInStatusBar.title",
      "settings.ClientSettingSwingUiBinding.unitsInStatusBar.description",
      () -> toggle(ClientSetting.showUnitsInStatusBar)),

  ZOOM_IN_STATUS_BAR(
      SettingsSection.STATUS_BAR,
      "settings.ClientSettingSwingUiBinding.zoomInStatusBar.title",
      "settings.ClientSettingSwingUiBinding.zoomInStatusBar.description",
      () -> toggle(ClientSetting.showZoomInStatusBar)),

  AA_FLYOVER_WARNING(
      SettingsSection.MOVING_UNITS,
      "settings.ClientSettingSwingUiBinding.showAaFlyoverWarning.title",
      "settings.ClientSettingSwingUiBinding.showAaFlyoverWarning.description",
      () -> toggle(ClientSetting.showAaFlyoverWarning)),

  POTENTIAL_SCRAMBLE_WARNING(
      SettingsSection.MOVING_UNITS,
      "settings.ClientSettingSwingUiBinding.showPotentialScrambleWarning.title",
      "settings.ClientSettingSwingUiBinding.showPotentialScrambleWarning.description",
      () -> toggle(ClientSetting.showPotentialScrambleWarning)),

  NOTIFY_ALL_UNITS_MOVED(
      SettingsSection.MOVING_UNITS,
      "settings.ClientSettingSwingUiBinding.notifyAllUnitsMoved.title",
      "settings.ClientSettingSwingUiBinding.notifyAllUnitsMoved.description",
      () -> toggle(ClientSetting.notifyAllUnitsMoved)),

  UNIT_SCROLLER_HIGHLIGHT_TERRITORY(
      SettingsSection.MOVING_UNITS,
      "settings.ClientSettingSwingUiBinding.unitScrollerHighlightTerritory.title",
      "settings.ClientSettingSwingUiBinding.unitScrollerHighlightTerritory.description",
      () -> toggle(ClientSetting.unitScrollerHighlightTerritory)),

  AI_MOVE_PAUSE_DURATION(
      SettingsSection.MOVING_UNITS,
      "settings.ClientSettingSwingUiBinding.aiMovePauseDuration.title",
      "settings.ClientSettingSwingUiBinding.aiMovePauseDuration.description",
      () -> intValueRange(ClientSetting.aiMovePauseDuration, 0, 3000, "ms")),

  BRING_BATTLE_WINDOW_TO_FRONT(
      SettingsSection.BATTLES,
      "settings.ClientSettingSwingUiBinding.bringBattleWindowToFront.title",
      "settings.ClientSettingSwingUiBinding.bringBattleWindowToFront.description",
      () -> toggle(ClientSetting.bringBattleWindowToFront)),

  SHOW_BATTLES_WHEN_OBSERVING(
      SettingsSection.BATTLES,
      "settings.ClientSettingSwingUiBinding.showBattlesWhenObserving.title",
      "settings.ClientSettingSwingUiBinding.showBattlesWhenObserving.description",
      () -> toggle(ClientSetting.showBattlesWhenObserving)),

  CONFIRM_DEFENSIVE_ROLLS(
      SettingsSection.BATTLES,
      "settings.ClientSettingSwingUiBinding.confirmDefensiveRolls.title",
      "settings.ClientSettingSwingUiBinding.confirmDefensiveRolls.description",
      () -> toggle(ClientSetting.confirmDefensiveRolls)),

  CONFIRM_ENEMY_CASUALTIES(
      SettingsSection.BATTLES,
      "settings.ClientSettingSwingUiBinding.confirmEnemyCasualties.title",
      "settings.ClientSettingSwingUiBinding.confirmEnemyCasualties.description",
      () -> toggle(ClientSetting.confirmEnemyCasualties)),

  SHOW_BATTLE_TUV(
      SettingsSection.BATTLES,
      "settings.ClientSettingSwingUiBinding.showBattleTuv.title",
      "settings.ClientSettingSwingUiBinding.showBattleTuv.description",
      () -> toggle(ClientSetting.showBattleTuv)),

  AI_COMBAT_STEP_PAUSE_DURATION(
      SettingsSection.BATTLES,
      "settings.ClientSettingSwingUiBinding.aiCombatStepPauseDuration.title",
      "settings.ClientSettingSwingUiBinding.aiCombatStepPauseDuration.description",
      () -> intValueRange(ClientSetting.aiCombatStepPauseDuration, 0, 3000, "ms")),

  BATTLE_CALC_SIMULATION_COUNT_DICE(
      SettingsSection.BATTLE_CALCULATOR,
      "settings.ClientSettingSwingUiBinding.battleCalcSimulationCountDice.title",
      "settings.ClientSettingSwingUiBinding.battleCalcSimulationCountDice.description",
      () -> intValueRange(ClientSetting.battleCalcSimulationCountDice, 10, 100_000, "")),

  BATTLE_CALC_SIMULATION_COUNT_LOW_LUCK(
      SettingsSection.BATTLE_CALCULATOR,
      "settings.ClientSettingSwingUiBinding.battleCalcSimulationCountLowLuck.title",
      "settings.ClientSettingSwingUiBinding.battleCalcSimulationCountLowLuck.description",
      () -> intValueRange(ClientSetting.battleCalcSimulationCountLowLuck, 10, 100_000, "")),

  POPUP_BATTLE_CALC_SIMULATION_COUNT(
      SettingsSection.BATTLE_CALCULATOR,
      "settings.ClientSettingSwingUiBinding.popupBattleCalcSimulationCount.title",
      "settings.ClientSettingSwingUiBinding.popupBattleCalcSimulationCount.description",
      () -> intValueRange(ClientSetting.popupBattleCalcSimulationCount, 0, 100_000, "")),

  CHAT_TIMES(
      SettingsSection.CHAT,
      "settings.ClientSettingSwingUiBinding.chatTimes.title",
      "settings.ClientSettingSwingUiBinding.chatTimes.description",
      () -> toggle(ClientSetting.showChatTimeSettings)),

  CHAT_MESSAGE_SOUND(
      SettingsSection.CHAT,
      "settings.ClientSettingSwingUiBinding.chatMessageSound.title",
      "",
      () -> toggle(SoundOptions.forClip(SoundPath.CLIP_CHAT_MESSAGE))),

  CHAT_JOIN_SOUND(
      SettingsSection.CHAT,
      "settings.ClientSettingSwingUiBinding.chatJoinSound.title",
      "",
      () -> toggle(SoundOptions.forClip(SoundPath.CLIP_CHAT_JOIN_GAME))),

  CHAT_SLAP_SOUND(
      SettingsSection.CHAT,
      "settings.ClientSettingSwingUiBinding.chatSlapSound.title",
      "",
      () -> toggle(SoundOptions.forClip(SoundPath.CLIP_CHAT_SLAP))),

  END_OF_TURN_REPORT(
      SettingsSection.TURN_REPORTS,
      "settings.ClientSettingSwingUiBinding.endOfTurnReport.title",
      "settings.ClientSettingSwingUiBinding.endOfTurnReport.description",
      () -> toggle(UiContext.showEndOfTurnReport)),

  TRIGGERED_NOTIFICATIONS(
      SettingsSection.TURN_REPORTS,
      "settings.ClientSettingSwingUiBinding.triggeredNotifications.title",
      "settings.ClientSettingSwingUiBinding.triggeredNotifications.description",
      () -> toggle(UiContext.showTriggeredNotifications)),

  TRIGGER_CHANCE_SUCCESSFUL(
      SettingsSection.TURN_REPORTS,
      "settings.ClientSettingSwingUiBinding.triggerChanceSuccessful.title",
      "settings.ClientSettingSwingUiBinding.triggerChanceSuccessful.description",
      () -> toggle(UiContext.showTriggerChanceSuccessful)),

  TRIGGER_CHANCE_FAILURE(
      SettingsSection.TURN_REPORTS,
      "settings.ClientSettingSwingUiBinding.triggerChanceFailure.title",
      "settings.ClientSettingSwingUiBinding.triggerChanceFailure.description",
      () -> toggle(UiContext.showTriggerChanceFailure)),

  LANGUAGE(
      SettingsSection.APPEARANCE,
      "settings.ClientSettingSwingUiBinding.language.title",
      "settings.ClientSettingSwingUiBinding.language.description",
      () ->
          selectionBox(
              ClientSetting.language,
              Language.class,
              List.of(Language.values()),
              Optional::of,
              Function.identity(),
              Language::getDisplayName)),

  LOOK_AND_FEEL(
      SettingsSection.APPEARANCE,
      "settings.ClientSettingSwingUiBinding.lookAndFeel.title",
      "settings.ClientSettingSwingUiBinding.lookAndFeel.description",
      ClientSettingSwingUiBinding::newLookAndFeelBox),

  UI_SCALE_PERCENT(
      SettingsSection.APPEARANCE,
      "settings.ClientSettingSwingUiBinding.uiScalePercent.title",
      "settings.ClientSettingSwingUiBinding.uiScalePercent.description",
      () -> intValueRange(ClientSetting.uiScalePercent, 75, 250, "%")),

  RELATIONSHIP_COLOR_SCHEME(
      SettingsSection.APPEARANCE,
      "settings.ClientSettingSwingUiBinding.relationshipColorScheme.title",
      "settings.ClientSettingSwingUiBinding.relationshipColorScheme.description",
      () ->
          relationshipColors(
              ClientSetting.relationshipColorScheme,
              ClientSetting.customWarColor,
              ClientSetting.customAlliedColor,
              ClientSetting.customNeutralColor)),

  SOUND_ENABLED(
      SettingsSection.SOUND,
      "settings.ClientSettingSwingUiBinding.soundEnabled.title",
      "settings.ClientSettingSwingUiBinding.soundEnabled.description",
      () -> toggle(ClientSetting.soundEnabled)),

  GAME_SOUNDS(
      SettingsSection.SOUND,
      "settings.ClientSettingSwingUiBinding.gameSounds.title",
      "settings.ClientSettingSwingUiBinding.gameSounds.description",
      () -> toggles(SoundOptions.getGameSoundsByTitle())),

  TRIPLEA_FORUM_SETTINGS(
      SettingsSection.FORUM_AND_EMAIL,
      "settings.ClientSettingSwingUiBinding.tripleaForumSettings.title",
      "settings.ClientSettingSwingUiBinding.tripleaForumSettings.description",
      () ->
          SelectionComponentFactory.forumPosterSettings(
              UrlConstants.TRIPLEA_FORUM,
              ClientSetting.tripleaForumUserId,
              ClientSetting.tripleaForumUsername,
              ClientSetting.tripleaForumToken)),

  AXIS_AND_ALLIES_FORUM_SETTINGS(
      SettingsSection.FORUM_AND_EMAIL,
      "settings.ClientSettingSwingUiBinding.axisAndAlliesForumSettings.title",
      "settings.ClientSettingSwingUiBinding.axisAndAlliesForumSettings.description",
      () ->
          SelectionComponentFactory.forumPosterSettings(
              UrlConstants.AXIS_AND_ALLIES_FORUM,
              ClientSetting.aaForumUserId,
              ClientSetting.aaForumUsername,
              ClientSetting.aaForumToken)),

  EMAIL_SETTINGS(
      SettingsSection.FORUM_AND_EMAIL,
      "settings.ClientSettingSwingUiBinding.emailSettings.title",
      "settings.ClientSettingSwingUiBinding.emailSettings.description",
      () ->
          SelectionComponentFactory.emailSettings(
              ClientSetting.emailServerHost,
              ClientSetting.emailServerPort,
              ClientSetting.emailServerSecurity,
              ClientSetting.emailUsername,
              ClientSetting.emailPassword)),

  SAVE_GAMES_FOLDER_PATH(
      SettingsSection.FOLDERS,
      "settings.ClientSettingSwingUiBinding.saveGamesFolderPath.title",
      "settings.ClientSettingSwingUiBinding.saveGamesFolderPath.description",
      () -> folderPath(ClientSetting.saveGamesFolderPath)),

  USER_MAPS_FOLDER_PATH(
      SettingsSection.FOLDERS,
      "settings.ClientSettingSwingUiBinding.userMapsFolderPath.title",
      "settings.ClientSettingSwingUiBinding.userMapsFolderPath.description",
      () -> folderPath(ClientSetting.mapFolderOverride)),

  PROXY_CHOICE(
      SettingsSection.NETWORK,
      "settings.ClientSettingSwingUiBinding.proxyChoice.title",
      "settings.ClientSettingSwingUiBinding.proxyChoice.description",
      () ->
          proxySettings(
              ClientSetting.proxyChoice, ClientSetting.proxyHost, ClientSetting.proxyPort)),

  SERVER_START_GAME_SYNC_WAIT_TIME(
      SettingsSection.NETWORK,
      "settings.ClientSettingSwingUiBinding.serverStartGameSyncWaitTime.title",
      "settings.ClientSettingSwingUiBinding.serverStartGameSyncWaitTime.description",
      () ->
          intValueRange(
              ClientSetting.serverStartGameSyncWaitTime,
              120,
              1500,
              I18n.text("settings.ClientSettingSwingUiBinding.unit.seconds"))),

  SERVER_OBSERVER_JOIN_WAIT_TIME(
      SettingsSection.NETWORK,
      "settings.ClientSettingSwingUiBinding.serverObserverJoinWaitTime.title",
      "settings.ClientSettingSwingUiBinding.serverObserverJoinWaitTime.description",
      () ->
          intValueRange(
              ClientSetting.serverObserverJoinWaitTime,
              60,
              1500,
              I18n.text("settings.ClientSettingSwingUiBinding.unit.seconds"))),

  SHOW_BETA_FEATURES(
      SettingsSection.BETA,
      "settings.ClientSettingSwingUiBinding.showBetaFeatures.title",
      "settings.ClientSettingSwingUiBinding.showBetaFeatures.description",
      () -> toggle(ClientSetting.showBetaFeatures)),

  USE_BOUNDED_CONTEXT_BATTLE_CALC(
      SettingsSection.BETA,
      "settings.ClientSettingSwingUiBinding.useBoundedContextBattleCalc.title",
      "settings.ClientSettingSwingUiBinding.useBoundedContextBattleCalc.description",
      () -> toggle(ClientSetting.useBoundedContextBattleCalc)),

  USE_WEBSOCKET_TRANSPORT(
      SettingsSection.BETA,
      "settings.ClientSettingSwingUiBinding.websocketTransport.title",
      "settings.ClientSettingSwingUiBinding.websocketTransport.description",
      () -> toggle(ClientSetting.useWebsocketTransport)),

  USE_INSTALL4J_UPDATER(
      SettingsSection.BETA,
      "settings.ClientSettingSwingUiBinding.useInstall4jUpdater.title",
      "settings.ClientSettingSwingUiBinding.useInstall4jUpdater.description",
      () -> toggle(ClientSetting.useInstall4jUpdater)),

  UPDATE_TO_EVERY_BUILD(
      SettingsSection.BETA,
      "settings.ClientSettingSwingUiBinding.updateToEveryBuild.title",
      "settings.ClientSettingSwingUiBinding.updateToEveryBuild.description",
      () -> toggle(ClientSetting.updateToEveryBuild)),

  SHOW_SERIALIZE_FEATURES(
      SettingsSection.BETA,
      "settings.ClientSettingSwingUiBinding.showSerializeFeatures.title",
      "settings.ClientSettingSwingUiBinding.showSerializeFeatures.description",
      () -> toggle(ClientSetting.showSerializeFeatures)),

  LOBBY_URI_OVERRIDE(
      SettingsSection.TEST_SERVERS,
      "settings.ClientSettingSwingUiBinding.lobbyUri.title",
      "",
      LobbySelectionViewFactory::build),

  DICE_ROLLER_URI(
      SettingsSection.TEST_SERVERS,
      "settings.ClientSettingSwingUiBinding.diceRollerUri.title",
      "settings.ClientSettingSwingUiBinding.diceRollerUri.description",
      SelectionComponentFactory::diceRollerOverrideSelection);

  @Getter(AccessLevel.PACKAGE)
  private final SettingsSection section;

  private final String titleKey;

  /** Blank for a row without a description. */
  private final String descriptionKey;

  private final Supplier<SelectionComponent<JComponent>> componentFactory;

  String getTitle() {
    return I18n.text(titleKey);
  }

  /** One or two sentences on what the title leaves open, or blank. */
  String getDescription() {
    return descriptionKey.isBlank() ? "" : I18n.text(descriptionKey);
  }

  SelectionComponent<JComponent> newSelectionComponent() {
    return componentFactory.get();
  }

  private static String toDisplayString(final UnitFlagDrawMode mode) {
    return switch (mode) {
      case NONE -> I18n.text("game.ViewMenu.flagsOff");
      case SMALL_FLAG -> I18n.text("game.ViewMenu.flagsSmall");
      case LARGE_FLAG -> I18n.text("game.ViewMenu.flagsLarge");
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
        I18n.text("settings.ClientSettingSwingUiBinding.lookAndFeel.note"));
  }
}
