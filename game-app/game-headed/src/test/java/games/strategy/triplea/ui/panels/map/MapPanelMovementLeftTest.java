package games.strategy.triplea.ui.panels.map;

import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.xml.TestMapGameData;
import java.math.BigDecimal;
import java.util.List;
import org.apache.commons.lang3.Range;
import org.junit.jupiter.api.Test;

final class MapPanelMovementLeftTest {
  private final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
  private final GamePlayer germans = gameData.getPlayerList().getPlayerId("Germans");
  private final Unit movesOne = infantry(gameData).createTemp(1, germans).getFirst();
  private final Unit movesTwo = armour(gameData).createTemp(1, germans).getFirst();
  private final Unit movesFour = fighter(gameData).createTemp(1, germans).getFirst();

  @Test
  void slowestAndFastestUnitSetTheRangeInAnyOrder() {
    assertThat(MapPanel.getMinAndMaxMovementLeft(List.of(movesOne, movesTwo, movesFour)))
        .isEqualTo(range(1, 4));
    assertThat(MapPanel.getMinAndMaxMovementLeft(List.of(movesFour, movesOne, movesTwo)))
        .isEqualTo(range(1, 4));
  }

  @Test
  void equallyFastUnitsHaveOneValue() {
    assertThat(MapPanel.getMinAndMaxMovementLeft(List.of(movesTwo, movesTwo)))
        .isEqualTo(range(2, 2));
  }

  @Test
  void noUnitsHaveNoMovementLeft() {
    assertThat(MapPanel.getMinAndMaxMovementLeft(List.of())).isEqualTo(range(0, 0));
  }

  private static Range<BigDecimal> range(final int min, final int max) {
    return Range.between(BigDecimal.valueOf(min), BigDecimal.valueOf(max));
  }
}
