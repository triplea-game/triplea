package games.strategy.triplea.ui.panels.map;

import games.strategy.engine.data.Territory;
import games.strategy.triplea.odds.calculator.BattleOddsOptions;
import games.strategy.triplea.odds.calculator.BattleOddsOptions.Option;
import java.util.Set;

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
    boolean calculating,
    BattleOddsOptions options,
    Set<Option> shownOptions) {

  /**
   * Units a side brings into the battle and how many of them are expected to survive.
   *
   * @param power what its units hit at, added up over their rolls
   */
  public record Side(int fighting, double surviving, int tuv, int power) {}

  public static BattleOddsCard calculating(
      final Territory territory, final BattleOddsOptions options, final Set<Option> shownOptions) {
    return new BattleOddsCard(
        territory,
        Double.NaN,
        Double.NaN,
        new Side(0, 0, 0, 0),
        new Side(0, 0, 0, 0),
        Double.NaN,
        true,
        options,
        shownOptions);
  }

  public BattleOddsCard asRecalculating(final BattleOddsOptions newOptions) {
    return new BattleOddsCard(
        territory,
        attackerWinChance,
        captureChance,
        attacker,
        defender,
        tuvSwing,
        true,
        newOptions,
        shownOptions);
  }

  boolean hasCaptureChance() {
    return !Double.isNaN(captureChance);
  }

  boolean hasResult() {
    return !Double.isNaN(attackerWinChance);
  }
}
