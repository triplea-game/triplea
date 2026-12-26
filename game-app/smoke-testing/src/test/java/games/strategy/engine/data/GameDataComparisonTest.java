package games.strategy.engine.data;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameDataUtils;
import games.strategy.engine.framework.ServerGame;
import java.io.IOException;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class GameDataComparisonTest {
  @BeforeAll
  static void setUp() throws IOException {
    GameTestUtils.setUp();
  }

  @Test
  void findsOnlyTheUnitThatWasHitInOneGame() {
    final ServerGame game = GameTestUtils.setUpGameWithAis("minimap.xml");
    final GameData original = game.getData();
    final GameData copy =
        GameDataUtils.cloneGameData(original, GameDataManager.Options.forSaveGame()).orElseThrow();
    assertThat(GameDataComparison.findDifferences(original, copy)).isEmpty();

    copy.getUnits().iterator().next().setHits(1);

    assertThat(GameDataComparison.findDifferences(original, copy))
        .singleElement()
        .asString()
        .endsWith(".hits: host has 0, client has 1");
    game.stopGame();
  }
}
