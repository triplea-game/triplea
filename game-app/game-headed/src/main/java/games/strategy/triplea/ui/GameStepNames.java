package games.strategy.triplea.ui;

import games.strategy.engine.framework.I18n;
import java.util.Map;
import lombok.experimental.UtilityClass;

/**
 * Translates the names of the steps of a turn for display. The names come from the map, most maps
 * use the same ones. The names themselves stay English, as the engine compares them.
 */
@UtilityClass
class GameStepNames {
  private static final Map<String, String> KEYS =
      Map.ofEntries(
          Map.entry("Activate Technology", "actions.GameStepNames.activateTechnology"),
          Map.entry("Airborne Attack Move", "actions.GameStepNames.airborneAttackMove"),
          Map.entry("Bid Placement", "actions.GameStepNames.bidPlacement"),
          Map.entry("Bid Purchase", "actions.GameStepNames.bidPurchase"),
          Map.entry("Buy During Combat Move", "actions.GameStepNames.buyDuringCombatMove"),
          Map.entry("Buy During Non Combat Move", "actions.GameStepNames.buyDuringNonCombatMove"),
          Map.entry("Combat", "actions.GameStepNames.combat"),
          Map.entry("Combat Move", "actions.GameStepNames.combatMove"),
          Map.entry("Non Combat Move", "actions.GameStepNames.nonCombatMove"),
          Map.entry("Place Units", "actions.GameStepNames.placeUnits"),
          Map.entry("Politics", "actions.GameStepNames.politics"),
          Map.entry("Purchase Units", "actions.GameStepNames.purchaseUnits"),
          Map.entry("Research Technology", "actions.GameStepNames.researchTechnology"),
          Map.entry("Round Complete", "actions.GameStepNames.roundComplete"),
          Map.entry("Turn Complete", "actions.GameStepNames.turnComplete"));

  /** Returns the step in the language of the user, or as it is if only the map knows it. */
  static String getDisplayName(final String stepName) {
    final String key = KEYS.get(stepName);
    return key == null ? stepName : I18n.text(key);
  }
}
