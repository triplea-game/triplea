package games.strategy.triplea.settings;

import games.strategy.engine.framework.I18n;

/**
 * Groups settings together. Each {@link GameSettingUiBinding} will map to one {@code SettingType}.
 * Each {@code SettingType} will have its own tab in the SettingsWindow, every ui binding with that
 * type will be shown on that tab.
 */
public enum SettingType {
  AI("settings.SettingType.ai"),

  BATTLE_SIMULATOR("settings.SettingType.battleSimulator"),

  COMBAT("settings.SettingType.combat"),

  GAME("settings.SettingType.game"),

  MAP_SCROLLING("settings.SettingType.mapScrolling"),

  NETWORK("settings.SettingType.network"),

  LOOK_AND_FEEL("settings.SettingType.uiTheme"),

  FOLDER_LOCATIONS("settings.SettingType.folders"),

  TESTING("settings.SettingType.testing"),

  PLAY_BY_FORUM_EMAIL("settings.SettingType.playByForumEmail");

  private final String tabTitleKey;

  SettingType(final String tabTitleKey) {
    this.tabTitleKey = tabTitleKey;
  }

  String getTabTitle() {
    return I18n.text(tabTitleKey);
  }
}
