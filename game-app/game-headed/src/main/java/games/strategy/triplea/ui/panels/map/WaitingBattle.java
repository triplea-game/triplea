package games.strategy.triplea.ui.panels.map;

import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.battle.BattleState.Side;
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
    @Nullable OpeningOdds odds,
    Side goodFor,
    boolean startedElsewhere) {
  public WaitingBattle(
      final Territory territory,
      final BattleType type,
      final @Nullable Territory foughtFirst,
      final List<Unit> attackers,
      final List<Unit> defenders) {
    this(territory, type, foughtFirst, attackers, defenders, null, Side.OFFENSE, false);
  }

  /**
   * @param goodFor whose good news is green
   */
  public WaitingBattle withOdds(final OpeningOdds odds, final Side goodFor) {
    return new WaitingBattle(
        territory, type, foughtFirst, attackers, defenders, odds, goodFor, startedElsewhere);
  }

  public static WaitingBattle startedElsewhere(
      final Territory territory, final List<Unit> attackers, final List<Unit> defenders) {
    return new WaitingBattle(
        territory, BattleType.NORMAL, null, attackers, defenders, null, Side.OFFENSE, true);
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
