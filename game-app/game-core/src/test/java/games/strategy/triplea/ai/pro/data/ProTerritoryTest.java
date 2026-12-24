package games.strategy.triplea.ai.pro.data;

import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProTerritoryTest {

  /**
   * A unit whose only move option is to stay put is recorded both as able to defend and as unable
   * to move. The battle calculator throws on a defender listed twice.
   */
  @Test
  void maxDefendersListsUnitThatCanOnlyStayPutOnce() {
    final GameData gameData = TestMapGameData.LHTR.getGameData();
    final ProTerritory germany =
        new ProTerritory(territory("Germany", gameData), new ProData(true));
    final List<Unit> infantry = infantry(gameData).create(2, germans(gameData));
    final Unit staysPut = infantry.get(0);
    final Unit canLeave = infantry.get(1);
    germany.addMaxUnits(List.of(staysPut, canLeave));
    germany.addCantMoveUnit(staysPut);

    assertThat(germany.getMaxDefenders()).containsExactlyInAnyOrder(staysPut, canLeave);
  }
}
