package games.strategy.triplea.ai.weak;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.japanese;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.triplea.xml.TestMapGameData;
import org.junit.jupiter.api.Test;

class WeakAiTest {
  /// The transports in 61 Sea Zone start the game loaded, 3 steps from an empty enemy territory.
  /// Those in 51 Sea Zone are only 2 steps from one, but come earlier in the list of territories.
  @Test
  void alternativeAmphibRouteIsTheShortestOne() {
    final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer japanese = japanese(gameData);
    addTo(territory("51 Sea Zone", gameData), infantry(gameData).create(1, japanese));

    final var route = WeakAi.getAlternativeAmphibRoute(japanese, gameData).orElseThrow();

    assertThat(route.getStart()).isEqualTo(territory("51 Sea Zone", gameData));
    assertThat(route.numberOfSteps()).isEqualTo(2);
  }
}
