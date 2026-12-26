package games.strategy.triplea.settings;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;

/** A group of settings on a {@link SettingsPage}, in the order the page shows them. */
@Getter(AccessLevel.PACKAGE)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
enum SettingsSection {
  MAP_DISPLAY(SettingsPage.MAP, "What the map shows"),
  MAP_MOVEMENT(SettingsPage.MAP, "Scrolling and zoom"),
  STATUS_BAR(SettingsPage.MAP, "Status bar"),
  MOVING_UNITS(SettingsPage.MOVING_UNITS),
  BATTLES(SettingsPage.BATTLES),
  BATTLE_CALCULATOR(SettingsPage.BATTLE_CALCULATOR),
  CHAT(SettingsPage.CHAT),
  TURN_REPORTS(SettingsPage.TURN_REPORTS),
  APPEARANCE(SettingsPage.APPEARANCE),
  SOUND(SettingsPage.SOUND),
  FORUM_AND_EMAIL(SettingsPage.FORUM_AND_EMAIL),
  FOLDERS(SettingsPage.NETWORK_AND_FOLDERS, "Folders"),
  NETWORK(SettingsPage.NETWORK_AND_FOLDERS, "Network"),
  BETA(SettingsPage.BETA_AND_TESTING, "Beta features"),
  TEST_SERVERS(SettingsPage.BETA_AND_TESTING, "Servers for testing");

  private final SettingsPage page;

  /** Blank if the page has only this section. */
  private final String heading;

  SettingsSection(final SettingsPage page) {
    this(page, "");
  }
}
