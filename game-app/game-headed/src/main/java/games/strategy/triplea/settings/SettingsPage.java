package games.strategy.triplea.settings;

import games.strategy.engine.framework.I18n;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * The pages of the settings window, in the order of its side list. A page covers one place in the
 * game, eg: the battle window, or something that applies everywhere.
 */
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public enum SettingsPage {
  MAP("settings.SettingsPage.map", Group.IN_THE_GAME),
  MOVING_UNITS("settings.SettingsPage.movingUnits", Group.IN_THE_GAME),
  BATTLES("settings.SettingsPage.battles", Group.IN_THE_GAME),
  BATTLE_CALCULATOR("settings.SettingsPage.battleCalculator", Group.IN_THE_GAME),
  CHAT("settings.SettingsPage.chat", Group.IN_THE_GAME),
  TURN_REPORTS("settings.SettingsPage.turnReports", Group.IN_THE_GAME),
  APPEARANCE("settings.SettingsPage.appearance", Group.EVERYWHERE),
  SOUND("settings.SettingsPage.sound", Group.EVERYWHERE),
  FORUM_AND_EMAIL("settings.SettingsPage.forumAndEmail", Group.EVERYWHERE),
  NETWORK_AND_FOLDERS("settings.SettingsPage.networkAndFolders", Group.EVERYWHERE),
  BETA_AND_TESTING("settings.SettingsPage.betaAndTesting", Group.EVERYWHERE);

  private final String titleKey;

  @Getter(AccessLevel.PACKAGE)
  private final Group group;

  String getTitle() {
    return I18n.text(titleKey);
  }

  /** The headings of the side list. */
  @AllArgsConstructor(access = AccessLevel.PRIVATE)
  enum Group {
    IN_THE_GAME("settings.SettingsPage.group.inTheGame"),
    EVERYWHERE("settings.SettingsPage.group.everywhere");

    private final String titleKey;

    String getTitle() {
      return I18n.text(titleKey);
    }
  }
}
