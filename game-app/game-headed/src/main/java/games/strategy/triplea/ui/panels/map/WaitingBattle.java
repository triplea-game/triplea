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
 */
public record WaitingBattle(
    Territory territory,
    BattleType type,
    @Nullable Territory foughtFirst,
    List<Unit> attackers,
    List<Unit> defenders) {
  boolean isReady() {
    return foughtFirst == null;
  }
}
