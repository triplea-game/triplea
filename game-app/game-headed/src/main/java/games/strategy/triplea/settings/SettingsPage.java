package games.strategy.triplea.settings;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * The pages of the settings window, in the order of its side list. A page covers one place in the
 * game, eg: the battle window, or something that applies everywhere.
 */
@Getter(AccessLevel.PACKAGE)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public enum SettingsPage {
  MAP("Map", Group.IN_THE_GAME, "the bar below the map"),
  MOVING_UNITS("Moving Units", Group.IN_THE_GAME, "the units panel"),
  BATTLES("Battles", Group.IN_THE_GAME, "the battle window"),
  BATTLE_CALCULATOR("Battle Calculator", Group.IN_THE_GAME, "the battle calculator"),
  CHAT("Chat", Group.IN_THE_GAME, "the chat"),
  TURN_REPORTS("Turn Reports", Group.IN_THE_GAME, "each report"),
  APPEARANCE("Appearance", Group.EVERYWHERE),
  SOUND("Sound", Group.EVERYWHERE),
  FORUM_AND_EMAIL("Forum & Email", Group.EVERYWHERE),
  NETWORK_AND_FOLDERS("Network & Folders", Group.EVERYWHERE),
  BETA_AND_TESTING("Beta & Testing", Group.EVERYWHERE);

  private final String title;
  private final Group group;

  /** Where the {@link SettingsGear} of this page sits, or blank if it has none. */
  private final String gearPlace;

  SettingsPage(final String title, final Group group) {
    this(title, group, "");
  }

  /** The headings of the side list. */
  @Getter(AccessLevel.PACKAGE)
  @AllArgsConstructor(access = AccessLevel.PRIVATE)
  enum Group {
    IN_THE_GAME("In the game"),
    EVERYWHERE("Everywhere");

    private final String title;
  }
}
