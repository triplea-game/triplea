package games.strategy.triplea.ui;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.ui.panels.map.BattleCard.Strengths;
import lombok.experimental.UtilityClass;

/** The numbers that units hit at in the game, for tests of other packages. */
@UtilityClass
public class EngineStrengths {
  public static Strengths in(final Territory territory, final GameData data) {
    return new BattleStrengths(data, BattleType.NORMAL, territory);
  }
}
