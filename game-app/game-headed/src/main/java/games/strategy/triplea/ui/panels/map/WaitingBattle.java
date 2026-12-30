package games.strategy.triplea.ui.panels.map;

import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import java.util.List;
import javax.annotation.Nullable;

/**
 * A battle that the player can choose to fight next.
 *
 * @param foughtFirst where another battle has to be fought before this one, or null
 * @param odds null for what the odds can't be worked out for, such as a bombing raid
 */
public record WaitingBattle(
    Territory territory,
    BattleType type,
    @Nullable Territory foughtFirst,
    List<Unit> attackers,
    List<Unit> defenders,
    @Nullable OpeningOdds odds) {
  public WaitingBattle(
      final Territory territory,
      final BattleType type,
      final @Nullable Territory foughtFirst,
      final List<Unit> attackers,
      final List<Unit> defenders) {
    this(territory, type, foughtFirst, attackers, defenders, null);
  }

  public WaitingBattle withOdds(final OpeningOdds odds) {
    return new WaitingBattle(territory, type, foughtFirst, attackers, defenders, odds);
  }

  void askForOdds() {
    if (odds != null) {
      odds.askFor();
    }
  }

  boolean isReady() {
    return foughtFirst == null;
  }
}
