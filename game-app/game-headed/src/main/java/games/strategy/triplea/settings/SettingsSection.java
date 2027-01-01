package games.strategy.triplea.settings;

import games.strategy.engine.framework.I18n;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;

/** A group of settings on a {@link SettingsPage}, in the order the page shows them. */
@AllArgsConstructor(access = AccessLevel.PRIVATE)
enum SettingsSection {
  MAP_DISPLAY(SettingsPage.MAP, "settings.SettingsSection.mapDisplay"),
  MAP_MOVEMENT(SettingsPage.MAP, "settings.SettingsSection.mapMovement"),
  STATUS_BAR(SettingsPage.MAP, "settings.SettingsSection.statusBar"),
  MOVING_UNITS(SettingsPage.MOVING_UNITS),
  BATTLES(SettingsPage.BATTLES),
  BATTLE_CALCULATOR(SettingsPage.BATTLE_CALCULATOR),
  CHAT(SettingsPage.CHAT),
  TURN_REPORTS(SettingsPage.TURN_REPORTS),
  APPEARANCE(SettingsPage.APPEARANCE),
  SOUND(SettingsPage.SOUND),
  FORUM_AND_EMAIL(SettingsPage.FORUM_AND_EMAIL),
  FOLDERS(SettingsPage.NETWORK_AND_FOLDERS, "settings.SettingsSection.folders"),
  NETWORK(SettingsPage.NETWORK_AND_FOLDERS, "settings.SettingsSection.network"),
  BETA(SettingsPage.BETA_AND_TESTING, "settings.SettingsSection.beta"),
  TEST_SERVERS(SettingsPage.BETA_AND_TESTING, "settings.SettingsSection.testServers");

  @Getter(AccessLevel.PACKAGE)
  private final SettingsPage page;

  /** Blank if the page has only this section. */
  private final String headingKey;

  SettingsSection(final SettingsPage page) {
    this(page, "");
  }

  String getHeading() {
    return headingKey.isBlank() ? "" : I18n.text(headingKey);
  }
}
