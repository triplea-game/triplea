package games.strategy.triplea.odds.calculator;

import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.triplea.odds.calculator.adapter.BoundedContextAggregateResults;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import org.junit.jupiter.api.Test;

class LazyBattleCalculatorTest extends AbstractClientSettingTestCase {
  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final LazyBattleCalculator calculator = new LazyBattleCalculator();

  @Test
  void changedSettingAppliesFromTheNextGameBinding() {
    ClientSetting.useBoundedContextBattleCalc.setValue(true);
    calculator.setGameData(gameData).join();
    assertThat(calculateOnce()).isInstanceOf(BoundedContextAggregateResults.class);

    ClientSetting.useBoundedContextBattleCalc.setValue(false);
    calculator.setGameData(gameData).join();
    assertThat(calculateOnce()).isInstanceOf(ListBackedAggregateResults.class);
  }

  private AggregateResults calculateOnce() {
    return calculator.calculate(
        russians(gameData),
        germans(gameData),
        territory("Germany", gameData),
        infantry(gameData).create(2, russians(gameData)),
        infantry(gameData).create(1, germans(gameData)),
        List.of(),
        List.of(),
        false,
        1);
  }
}
