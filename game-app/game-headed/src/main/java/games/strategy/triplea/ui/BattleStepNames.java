package games.strategy.triplea.ui;

import static games.strategy.triplea.delegate.battle.BattleStepStrings.AIR_ATTACK_NON_SUBS;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.AIR_DEFEND_NON_SUBS;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.AIR_FIRE_NON_SUBS;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.ATTACKER_WITHDRAW;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.CASUALTIES_SUFFIX;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.CASUALTIES_WITHOUT_SPACE_SUFFIX;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.FIRE_SUFFIX;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.FIRST_STRIKE_UNITS;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.LAND_PARATROOPS;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.NAVAL_BOMBARD;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.NOTIFY_PREFIX;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.REMOVE_BOMBARDMENT_CASUALTIES;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.REMOVE_CASUALTIES;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.REMOVE_SNEAK_ATTACK_CASUALTIES;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.REMOVE_UNESCORTED_TRANSPORTS;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.SELECT_PREFIX;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.SUBMERGE_SUBS_VS_AIR_ONLY;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.SUBS_SUBMERGE;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.SUBS_WITHDRAW;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.UNITS;

import games.strategy.engine.framework.I18n;
import games.strategy.triplea.delegate.battle.AirBattle;
import games.strategy.triplea.delegate.battle.BattleStepStrings;
import games.strategy.triplea.delegate.battle.StrategicBombingRaidBattle;
import java.util.List;
import java.util.Map;
import lombok.experimental.UtilityClass;

/**
 * Translates the names of battle steps for display. The server builds the names from {@link
 * BattleStepStrings} and sends them to all players, so the names themselves stay English.
 */
@UtilityClass
class BattleStepNames {
  /** Keys of the steps without variable parts. */
  private static final Map<String, String> STEP_KEYS =
      Map.ofEntries(
          Map.entry(AIR_ATTACK_NON_SUBS, "actions.BattleStepNames.airAttackNonSubs"),
          Map.entry(AIR_DEFEND_NON_SUBS, "actions.BattleStepNames.airDefendNonSubs"),
          Map.entry(LAND_PARATROOPS, "actions.BattleStepNames.landParatroopers"),
          Map.entry(
              REMOVE_BOMBARDMENT_CASUALTIES, "actions.BattleStepNames.removeBombardmentCasualties"),
          Map.entry(REMOVE_CASUALTIES, "actions.BattleStepNames.removeCasualties"),
          Map.entry(
              REMOVE_SNEAK_ATTACK_CASUALTIES,
              "actions.BattleStepNames.removeSneakAttackCasualties"),
          Map.entry(
              REMOVE_UNESCORTED_TRANSPORTS, "actions.BattleStepNames.removeUnescortedTransports"),
          Map.entry(SUBMERGE_SUBS_VS_AIR_ONLY, "actions.BattleStepNames.submergeSubsVsOnlyAir"),
          Map.entry(AirBattle.AIR_BATTLE, "actions.BattleStepNames.airBattle"),
          Map.entry(AirBattle.INTERCEPTORS_LAUNCH, "actions.BattleStepNames.interceptorsLaunch"),
          Map.entry(AirBattle.ATTACKERS_FIRE, "actions.BattleStepNames.attackersFire"),
          Map.entry(AirBattle.DEFENDERS_FIRE, "actions.BattleStepNames.defendersFire"),
          Map.entry(AirBattle.ATTACKERS_WITHDRAW, "actions.BattleStepNames.attackersWithdraw"),
          Map.entry(AirBattle.DEFENDERS_WITHDRAW, "actions.BattleStepNames.defendersWithdraw"),
          Map.entry(
              StrategicBombingRaidBattle.RAID, "actions.BattleStepNames.strategicBombingRaid"));

  /** Keys of the groups of firing units. A unit type can follow the name of a group. */
  private static final Map<String, String> GROUP_KEYS =
      Map.of(
          AIR_FIRE_NON_SUBS, "actions.BattleStepNames.airVsNonSubs",
          FIRST_STRIKE_UNITS, "actions.BattleStepNames.firstStrikeUnits",
          NAVAL_BOMBARD, "actions.BattleStepNames.navalBombardment",
          UNITS, "actions.BattleStepNames.units");

  /** The first match counts: "units" is also a part of "first strike units". */
  private static final List<String> GROUPS =
      List.of(FIRST_STRIKE_UNITS, AIR_FIRE_NON_SUBS, NAVAL_BOMBARD, UNITS);

  /** From FiringGroup. A unit type can follow. */
  private static final String SUICIDE_SUFFIX = " suicide";

  /** Returns the step in the language of the user, or as it is if the step is unknown. */
  static String getDisplayName(final String step) {
    final String key = STEP_KEYS.get(step);
    if (key != null) {
      return I18n.text(key);
    }
    if (step.endsWith(SUBS_SUBMERGE)) {
      return I18n.text("actions.BattleStepNames.submergeSubs", removeSuffix(step, SUBS_SUBMERGE));
    }
    if (step.endsWith(SUBS_WITHDRAW)) {
      return I18n.text("actions.BattleStepNames.withdrawSubs", removeSuffix(step, SUBS_WITHDRAW));
    }
    if (step.endsWith(ATTACKER_WITHDRAW)) {
      return I18n.text("actions.BattleStepNames.withdraw", removeSuffix(step, ATTACKER_WITHDRAW));
    }
    if (step.endsWith(FIRE_SUFFIX)) {
      return getFireDisplayName(removeSuffix(step, FIRE_SUFFIX));
    }
    if (step.endsWith(CASUALTIES_SUFFIX) && step.contains(SELECT_PREFIX)) {
      return getSelectDisplayName(step);
    }
    if (step.endsWith(CASUALTIES_SUFFIX) && step.contains(NOTIFY_PREFIX)) {
      return getNotifyDisplayName(step);
    }
    return step;
  }

  /**
   * Handles "player", "player group" and, in bombing raids, only the type of the AA guns. Groups of
   * AA guns have names from the map, so they can not be told apart from the player.
   */
  private static String getFireDisplayName(final String playerAndGroup) {
    for (final String group : GROUPS) {
      final int index = playerAndGroup.indexOf(" " + group);
      if (index > 0) {
        return I18n.text(
            "actions.BattleStepNames.fireGroup",
            playerAndGroup.substring(0, index),
            getGroupDisplayName(playerAndGroup.substring(index + 1)));
      }
    }
    return I18n.text("actions.BattleStepNames.fire", playerAndGroup);
  }

  private static String getSelectDisplayName(final String step) {
    final int index = step.indexOf(SELECT_PREFIX);
    final String player = step.substring(0, index);
    final String rest = step.substring(index + SELECT_PREFIX.length());
    if (rest.equals(CASUALTIES_WITHOUT_SPACE_SUFFIX)) {
      return I18n.text("actions.BattleStepNames.selectCasualties", player);
    }
    final String group = getGroupDisplayName(removeSuffix(rest, CASUALTIES_SUFFIX));
    return player.isEmpty()
        ? I18n.text("actions.BattleStepNames.selectRaidCasualties", group)
        : I18n.text("actions.BattleStepNames.selectGroupCasualties", player, group);
  }

  private static String getNotifyDisplayName(final String step) {
    final int index = step.indexOf(NOTIFY_PREFIX);
    final String player = step.substring(0, index);
    final String rest = step.substring(index + NOTIFY_PREFIX.length());
    if (rest.equals(CASUALTIES_WITHOUT_SPACE_SUFFIX)) {
      return I18n.text("actions.BattleStepNames.notifyCasualties", player);
    }
    final String group = getGroupDisplayName(removeSuffix(rest, CASUALTIES_SUFFIX));
    return player.isEmpty()
        ? I18n.text("actions.BattleStepNames.notifyRaidCasualties", group)
        : I18n.text("actions.BattleStepNames.notifyGroupCasualties", player, group);
  }

  private static String getGroupDisplayName(final String group) {
    final int suicideIndex = group.indexOf(SUICIDE_SUFFIX);
    if (suicideIndex > 0) {
      return I18n.text(
          "actions.BattleStepNames.suicideGroup",
          getGroupDisplayName(group.substring(0, suicideIndex)),
          group.substring(suicideIndex + SUICIDE_SUFFIX.length()));
    }
    for (final String name : GROUPS) {
      if (group.equals(name) || group.startsWith(name + " ")) {
        return I18n.text(GROUP_KEYS.get(name)) + group.substring(name.length());
      }
    }
    return group;
  }

  private static String removeSuffix(final String text, final String suffix) {
    return text.substring(0, text.length() - suffix.length());
  }
}
