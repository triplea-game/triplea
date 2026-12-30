package games.strategy.triplea.settings;

import static games.strategy.triplea.settings.SelectionComponentFactory.booleanRadioButtons;
import static games.strategy.triplea.settings.SelectionComponentFactory.diceRollerOverrideSelection;
import static games.strategy.triplea.settings.SelectionComponentFactory.folderPath;
import static games.strategy.triplea.settings.SelectionComponentFactory.intValueRange;
import static games.strategy.triplea.settings.SelectionComponentFactory.proxySettings;
import static games.strategy.triplea.settings.SelectionComponentFactory.relationshipColors;
import static games.strategy.triplea.settings.SelectionComponentFactory.selectionBox;

import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.Language;
import games.strategy.engine.framework.lookandfeel.LookAndFeel;
import games.strategy.triplea.UrlConstants;
import games.strategy.triplea.odds.calculator.BattleOddsOptions.LossOrder;
import games.strategy.triplea.settings.lobby.LobbySelectionViewFactory;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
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
      "settings.ClientSettingSwingUiBinding.aiMovePauseDuration.title",
      SettingType.AI,
      "settings.ClientSettingSwingUiBinding.aiMovePauseDuration.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.aiMovePauseDuration, 0, 3000);
    }
  },

  AI_COMBAT_STEP_PAUSE_DURATION_BINDING(
      "settings.ClientSettingSwingUiBinding.aiCombatStepPauseDuration.title",
      SettingType.AI,
      "settings.ClientSettingSwingUiBinding.aiCombatStepPauseDuration.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.aiCombatStepPauseDuration, 0, 3000);
    }
  },

  ARROW_KEY_SCROLL_SPEED_BINDING(
      "settings.ClientSettingSwingUiBinding.arrowKeyScrollSpeed.title",
      SettingType.MAP_SCROLLING,
      "settings.ClientSettingSwingUiBinding.arrowKeyScrollSpeed.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.arrowKeyScrollSpeed, 0, 500);
    }
  },

  MAP_ZOOM_FACTOR_BINDING(
      "settings.ClientSettingSwingUiBinding.mapZoomFactor.title",
      SettingType.MAP_SCROLLING,
      "settings.ClientSettingSwingUiBinding.mapZoomFactor.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.mapZoomFactor, 1, 100);
    }
  },

  BATTLE_CALC_SIMULATION_COUNT_DICE_BINDING(
      "settings.ClientSettingSwingUiBinding.battleCalcSimulationCountDice.title",
      SettingType.BATTLE_SIMULATOR,
      "settings.ClientSettingSwingUiBinding.battleCalcSimulationCountDice.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.battleCalcSimulationCountDice, 10, 100_000);
    }
  },

  BATTLE_CALC_SIMULATION_COUNT_LOW_LUCK_BINDING(
      "settings.ClientSettingSwingUiBinding.battleCalcSimulationCountLowLuck.title",
      SettingType.BATTLE_SIMULATOR,
      "settings.ClientSettingSwingUiBinding.battleCalcSimulationCountLowLuck.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.battleCalcSimulationCountLowLuck, 10, 100_000);
    }
  },

  POPUP_BATTLE_CALC_SIMULATION_COUNT_BINDING(
      "settings.ClientSettingSwingUiBinding.popupBattleCalcSimulationCount.title",
      SettingType.BATTLE_SIMULATOR,
      "settings.ClientSettingSwingUiBinding.popupBattleCalcSimulationCount.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.popupBattleCalcSimulationCount, 0, 100_000);
    }
  },

  POPUP_ATTACKER_LOSS_ORDER_BINDING(
      "settings.ClientSettingSwingUiBinding.popupAttackerLossOrder.title",
      SettingType.BATTLE_SIMULATOR,
      "settings.ClientSettingSwingUiBinding.popupAttackerLossOrder.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return selectionBox(
          ClientSetting.popupAttackerLossOrder,
          LossOrder.class,
          List.of(LossOrder.values()),
          value -> Optional.of(LossOrder.fromSetting(value)),
          LossOrder::name,
          LossOrder::text);
    }
  },

  POPUP_KEEP_ONE_ATTACKING_LAND_UNIT_BINDING(
      "settings.ClientSettingSwingUiBinding.popupKeepOneAttackingLandUnit.title",
      SettingType.BATTLE_SIMULATOR,
      "settings.ClientSettingSwingUiBinding.popupKeepOneAttackingLandUnit.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.popupKeepOneAttackingLandUnit);
    }
  },

  CONFIRM_DEFENSIVE_ROLLS_BINDING(
      "settings.ClientSettingSwingUiBinding.confirmDefensiveRolls.title",
      SettingType.COMBAT,
      "settings.ClientSettingSwingUiBinding.confirmDefensiveRolls.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.confirmDefensiveRolls);
    }
  },

  CONFIRM_ENEMY_CASUALTIES_BINDING(
      "settings.ClientSettingSwingUiBinding.confirmEnemyCasualties.title",
      SettingType.COMBAT,
      "settings.ClientSettingSwingUiBinding.confirmEnemyCasualties.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.confirmEnemyCasualties);
    }
  },

  SHOW_BATTLE_TUV_BINDING(
      "settings.ClientSettingSwingUiBinding.showBattleTuv.title",
      SettingType.COMBAT,
      "settings.ClientSettingSwingUiBinding.showBattleTuv.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.showBattleTuv);
    }
  },

  DICE_ROLLER_URI(
      "settings.ClientSettingSwingUiBinding.diceRollerUri.title",
      SettingType.TESTING,
      "settings.ClientSettingSwingUiBinding.diceRollerUri.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return diceRollerOverrideSelection();
    }
  },

  SPACE_BAR_CONFIRMS_CASUALTIES_BINDING(
      "settings.ClientSettingSwingUiBinding.spaceBarConfirmsCasualties.title",
      SettingType.COMBAT,
      "settings.ClientSettingSwingUiBinding.spaceBarConfirmsCasualties.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.spaceBarConfirmsCasualties);
    }
  },

  SHOW_AA_FLYOVER_WARNING(
      "settings.ClientSettingSwingUiBinding.showAaFlyoverWarning.title",
      SettingType.COMBAT,
      "settings.ClientSettingSwingUiBinding.showAaFlyoverWarning.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.showAaFlyoverWarning);
    }
  },

  SHOW_POTENTIAL_SCRAMBLE_WARNING(
      "settings.ClientSettingSwingUiBinding.showPotentialScrambleWarning.title",
      SettingType.COMBAT,
      "settings.ClientSettingSwingUiBinding.showPotentialScrambleWarning.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.showPotentialScrambleWarning);
    }
  },

  LANGUAGE_BINDING(
      "settings.ClientSettingSwingUiBinding.language.title",
      SettingType.LOOK_AND_FEEL,
      "settings.ClientSettingSwingUiBinding.language.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return selectionBox(
          ClientSetting.language,
          Language.class,
          List.of(Language.values()),
          Optional::of,
          Function.identity(),
          Language::getDisplayName);
    }
  },

  LOOK_AND_FEEL_PREF_BINDING(
      "settings.ClientSettingSwingUiBinding.lookAndFeel.title",
      SettingType.LOOK_AND_FEEL,
      "settings.ClientSettingSwingUiBinding.lookAndFeel.description") {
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
      "settings.ClientSettingSwingUiBinding.relationshipColorScheme.title",
      SettingType.LOOK_AND_FEEL,
      "settings.ClientSettingSwingUiBinding.relationshipColorScheme.description") {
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
      "settings.ClientSettingSwingUiBinding.uiScalePercent.title",
      SettingType.LOOK_AND_FEEL,
      "settings.ClientSettingSwingUiBinding.uiScalePercent.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.uiScalePercent, 75, 250);
    }
  },

  MAP_EDGE_SCROLL_SPEED_BINDING(
      "settings.ClientSettingSwingUiBinding.mapEdgeScrollSpeed.title",
      SettingType.MAP_SCROLLING,
      "settings.ClientSettingSwingUiBinding.mapEdgeScrollSpeed.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.mapEdgeScrollSpeed, 0, 300);
    }
  },

  MAP_EDGE_SCROLL_ZONE_SIZE_BINDING(
      "settings.ClientSettingSwingUiBinding.mapEdgeScrollZoneSize.title",
      SettingType.MAP_SCROLLING,
      "settings.ClientSettingSwingUiBinding.mapEdgeScrollZoneSize.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.mapEdgeScrollZoneSize, 0, 300);
    }
  },

  NOTIFY_ALL_UNITS_MOVED(
      "settings.ClientSettingSwingUiBinding.notifyAllUnitsMoved.title",
      SettingType.GAME,
      "settings.ClientSettingSwingUiBinding.notifyAllUnitsMoved.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.notifyAllUnitsMoved);
    }
  },

  PROXY_CHOICE(
      "settings.ClientSettingSwingUiBinding.proxyChoice.title",
      SettingType.NETWORK,
      "settings.ClientSettingSwingUiBinding.proxyChoice.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return proxySettings(
          ClientSetting.proxyChoice, ClientSetting.proxyHost, ClientSetting.proxyPort);
    }
  },

  SERVER_START_GAME_SYNC_WAIT_TIME_BINDING(
      "settings.ClientSettingSwingUiBinding.serverStartGameSyncWaitTime.title",
      SettingType.NETWORK,
      "settings.ClientSettingSwingUiBinding.serverStartGameSyncWaitTime.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.serverStartGameSyncWaitTime, 120, 1500);
    }
  },

  SERVER_OBSERVER_JOIN_WAIT_TIME_BINDING(
      "settings.ClientSettingSwingUiBinding.serverObserverJoinWaitTime.title",
      SettingType.NETWORK,
      "settings.ClientSettingSwingUiBinding.serverObserverJoinWaitTime.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.serverObserverJoinWaitTime, 60, 1500);
    }
  },

  SHOW_BATTLES_ON_MAP_BINDING(
      "settings.ClientSettingSwingUiBinding.showBattlesOnMap.title",
      SettingType.COMBAT,
      "settings.ClientSettingSwingUiBinding.showBattlesOnMap.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.showBattlesOnMap);
    }
  },

  PLAY_BATTLES_IN_A_ROW_BINDING(
      "settings.ClientSettingSwingUiBinding.playBattlesInARow.title",
      SettingType.COMBAT,
      "settings.ClientSettingSwingUiBinding.playBattlesInARow.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.playBattlesInARow);
    }
  },

  SPIN_BATTLE_DICE_BINDING(
      "settings.ClientSettingSwingUiBinding.spinBattleDice.title",
      SettingType.COMBAT,
      "settings.ClientSettingSwingUiBinding.spinBattleDice.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.spinBattleDice);
    }
  },

  SHOW_BATTLE_BOOSTS_BINDING(
      "settings.ClientSettingSwingUiBinding.showBattleBoosts.title",
      SettingType.COMBAT,
      "settings.ClientSettingSwingUiBinding.showBattleBoosts.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.showBattleBoosts);
    }
  },

  SHOW_EXPECTED_HITS_BINDING(
      "settings.ClientSettingSwingUiBinding.showExpectedHits.title",
      SettingType.COMBAT,
      "settings.ClientSettingSwingUiBinding.showExpectedHits.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.showExpectedHits);
    }
  },

  SHOW_BATTLES_WHEN_OBSERVING_BINDING(
      "settings.ClientSettingSwingUiBinding.showBattlesWhenObserving.title",
      SettingType.GAME,
      "settings.ClientSettingSwingUiBinding.showBattlesWhenObserving.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.showBattlesWhenObserving);
    }
  },

  SHOW_BETA_FEATURES_BINDING(
      "settings.ClientSettingSwingUiBinding.showBetaFeatures.title",
      SettingType.TESTING,
      "settings.ClientSettingSwingUiBinding.showBetaFeatures.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.showBetaFeatures);
    }
  },

  SHOW_SERIALIZE_FEATURES_BINDING(
      "settings.ClientSettingSwingUiBinding.showSerializeFeatures.title",
      SettingType.TESTING,
      "settings.ClientSettingSwingUiBinding.showSerializeFeatures.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.showSerializeFeatures);
    }
  },

  USE_BOUNDED_CONTEXT_BATTLE_CALC(
      "settings.ClientSettingSwingUiBinding.useBoundedContextBattleCalc.title",
      SettingType.TESTING,
      "settings.ClientSettingSwingUiBinding.useBoundedContextBattleCalc.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.useBoundedContextBattleCalc);
    }
  },

  USE_WEBSOCKET_TRANSPORT(
      "settings.ClientSettingSwingUiBinding.websocketTransport.title",
      SettingType.TESTING,
      "settings.ClientSettingSwingUiBinding.websocketTransport.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.useWebsocketTransport);
    }
  },

  USE_INSTALL4J_UPDATER_BINDING(
      "settings.ClientSettingSwingUiBinding.useInstall4jUpdater.title",
      SettingType.TESTING,
      "settings.ClientSettingSwingUiBinding.useInstall4jUpdater.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.useInstall4jUpdater);
    }
  },

  UPDATE_TO_EVERY_BUILD_BINDING(
      "settings.ClientSettingSwingUiBinding.updateToEveryBuild.title",
      SettingType.TESTING,
      "settings.ClientSettingSwingUiBinding.updateToEveryBuild.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.updateToEveryBuild);
    }
  },

  LOBBY_URI_OVERRIDE_BINDING(
      "settings.ClientSettingSwingUiBinding.lobbyUri.title",
      SettingType.TESTING,
      "settings.ClientSettingSwingUiBinding.lobbyUri.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return LobbySelectionViewFactory.build();
    }
  },

  SAVE_GAMES_FOLDER_PATH_BINDING(
      "settings.ClientSettingSwingUiBinding.saveGamesFolderPath.title",
      SettingType.FOLDER_LOCATIONS,
      "settings.ClientSettingSwingUiBinding.saveGamesFolderPath.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return folderPath(ClientSetting.saveGamesFolderPath);
    }
  },

  USER_MAPS_FOLDER_PATH_BINDING(
      "settings.ClientSettingSwingUiBinding.userMapsFolderPath.title",
      SettingType.FOLDER_LOCATIONS,
      "settings.ClientSettingSwingUiBinding.userMapsFolderPath.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return folderPath(ClientSetting.mapFolderOverride);
    }
  },

  WHEEL_SCROLL_AMOUNT_BINDING(
      "settings.ClientSettingSwingUiBinding.wheelScrollAmount.title",
      SettingType.MAP_SCROLLING,
      "settings.ClientSettingSwingUiBinding.wheelScrollAmount.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return intValueRange(ClientSetting.wheelScrollAmount, 10, 300);
    }
  },

  EMAIL_SETTINGS(
      "settings.ClientSettingSwingUiBinding.emailSettings.title",
      SettingType.PLAY_BY_FORUM_EMAIL,
      "settings.ClientSettingSwingUiBinding.emailSettings.description") {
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
      "settings.ClientSettingSwingUiBinding.tripleaForumSettings.title",
      SettingType.PLAY_BY_FORUM_EMAIL,
      "settings.ClientSettingSwingUiBinding.tripleaForumSettings.description") {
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
      "settings.ClientSettingSwingUiBinding.axisAndAlliesForumSettings.title",
      SettingType.PLAY_BY_FORUM_EMAIL,
      "settings.ClientSettingSwingUiBinding.axisAndAlliesForumSettings.description") {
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
      "settings.ClientSettingSwingUiBinding.unitScrollerHighlightTerritory.title",
      SettingType.GAME,
      "settings.ClientSettingSwingUiBinding.unitScrollerHighlightTerritory.description") {
    @Override
    public SelectionComponent<JComponent> newSelectionComponent() {
      return booleanRadioButtons(ClientSetting.unitScrollerHighlightTerritory);
    }
  };

  private final String titleKey;

  @Getter(onMethod_ = {@Override})
  private final SettingType type;

  private final String descriptionKey;

  @Override
  public String getTitle() {
    return I18n.text(titleKey);
  }

  public String getDescription() {
    return I18n.text(descriptionKey);
  }
}
