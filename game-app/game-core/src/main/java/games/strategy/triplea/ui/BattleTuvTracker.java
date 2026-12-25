package games.strategy.triplea.ui;

import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.delegate.battle.BattleState;
import games.strategy.triplea.util.TuvUtils;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import org.triplea.java.collections.IntegerMap;

/** Total unit value (TUV) each side of a battle has lost so far, for the live TUV swing. */
final class BattleTuvTracker {
  private final IntegerMap<UnitType> attackerCosts;
  private final IntegerMap<UnitType> defenderCosts;
  private final Set<Unit> attackerLost = new LinkedHashSet<>();
  private final Set<Unit> defenderLost = new LinkedHashSet<>();

  record Summary(int attackerTotal, int attackerLost, int defenderTotal, int defenderLost) {
    int attackerRemaining() {
      return attackerTotal - attackerLost;
    }

    int defenderRemaining() {
      return defenderTotal - defenderLost;
    }

    /** TUV the attacker came out ahead by; negative when the defender is ahead. */
    int attackerSwing() {
      return defenderLost - attackerLost;
    }
  }

  BattleTuvTracker(
      final IntegerMap<UnitType> attackerCosts, final IntegerMap<UnitType> defenderCosts) {
    this.attackerCosts = attackerCosts;
    this.defenderCosts = defenderCosts;
  }

  void addLosses(final BattleState.Side side, final Collection<Unit> killed) {
    (side == BattleState.Side.OFFENSE ? attackerLost : defenderLost).addAll(killed);
  }

  Summary summarize(final Collection<Unit> attackersLeft, final Collection<Unit> defendersLeft) {
    return new Summary(
        total(attackersLeft, attackerLost, attackerCosts),
        TuvUtils.getTuv(attackerLost, attackerCosts),
        total(defendersLeft, defenderLost, defenderCosts),
        TuvUtils.getTuv(defenderLost, defenderCosts));
  }

  private static int total(
      final Collection<Unit> left, final Set<Unit> lost, final IntegerMap<UnitType> costs) {
    final Set<Unit> all = new LinkedHashSet<>(left);
    all.addAll(lost);
    return TuvUtils.getTuv(all, costs);
  }
}
