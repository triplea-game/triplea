package games.strategy.engine.random;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GamePlayer;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.triplea.java.collections.IntegerMap;

/** Statistics of a map with six-sided dice, on which a trigger can fire with a chance of 1:100. */
class RandomStatsDetailsTest {
  private static DiceStatistic totalStats(final Map<Integer, Integer> countsByRoll) {
    final Map<GamePlayer, IntegerMap<Integer>> countsByPlayer = new HashMap<>();
    countsByPlayer.put(null, IntegerMap.of(countsByRoll));
    return new RandomStatsDetails(countsByPlayer, 6).getTotalStats();
  }

  @Test
  void noStatisticsWhenAllRollsAreAboveTheDiceSides() {
    assertThat(totalStats(Map.of(57, 1)).getTotal()).isZero();
  }

  @Test
  void rollsAboveTheDiceSidesDoNotCount() {
    final DiceStatistic stats = totalStats(Map.of(2, 1, 5, 2, 57, 1));

    assertThat(stats.getTotal()).isEqualTo(3);
    assertThat(stats.getAverage()).isEqualTo(4);
    assertThat(stats.getMedian()).isEqualTo(5);
  }
}
