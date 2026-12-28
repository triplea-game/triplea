package games.strategy.triplea.ui.panels.map;

import games.strategy.engine.data.Territory;

/**
 * The odds summary shown beside a pending battle on the map. {@code calculating} with no previous
 * result has NaN numbers; with a previous result the old numbers are shown greyed out.
 */
public record BattleOddsCard(
    Territory territory,
    double attackerWinChance, // 0 to 1
    double captureChance, // 0 to 1, NaN where there is nothing to take over
    Side attacker,
    Side defender,
    double tuvSwing,
    boolean calculating) {

  /** Units a side brings into the battle and how many of them are expected to survive. */
  public record Side(int fighting, double surviving) {}

  public static BattleOddsCard calculating(final Territory territory) {
    return new BattleOddsCard(
        territory, Double.NaN, Double.NaN, new Side(0, 0), new Side(0, 0), Double.NaN, true);
  }

  public BattleOddsCard asRecalculating() {
    return new BattleOddsCard(
        territory, attackerWinChance, captureChance, attacker, defender, tuvSwing, true);
  }

  boolean hasCaptureChance() {
    return !Double.isNaN(captureChance);
  }

  boolean hasResult() {
    return !Double.isNaN(attackerWinChance);
  }
}
