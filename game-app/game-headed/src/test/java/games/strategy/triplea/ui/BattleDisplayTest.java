package games.strategy.triplea.ui;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import java.util.List;
import org.junit.jupiter.api.Test;

class BattleDisplayTest {
  private final GameData gameData = new GameData();
  private final Territory egypt = new Territory("Egypt", gameData);
  private final Territory libya = new Territory("Libya", gameData);
  private final Territory sudan = new Territory("Sudan", gameData);

  @Test
  void singleRetreatOptionIsTheDestination() {
    assertThat(BattleDisplay.getOnlyRetreatDestination(List.of(libya), egypt)).contains(libya);
  }

  @Test
  void battleSiteIsNotARetreatDestination() {
    assertThat(BattleDisplay.getOnlyRetreatDestination(List.of(egypt), egypt)).isEmpty();
  }

  @Test
  void severalRetreatOptionsLeaveTheDestinationOpen() {
    assertThat(BattleDisplay.getOnlyRetreatDestination(List.of(libya, sudan), egypt)).isEmpty();
  }
}
