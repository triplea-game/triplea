package games.strategy.engine.random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.random.IRandomStats.DiceType;
import games.strategy.net.Messengers;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.triplea.java.collections.IntegerMap;

class RandomStatsTest {
  @Test
  void onlyCombatRollsAreCountedForThePlayer() {
    final RandomStats randomStats = new RandomStats(mock(Messengers.class));
    final GamePlayer germans = new GamePlayer("Germans", new GameData());

    // Dice are recorded from 0, so 0 is a roll of 1.
    randomStats.addRandom(0, null, DiceType.ENGINE);
    randomStats.addRandom(new int[] {1, 1}, germans, DiceType.COMBAT);
    randomStats.addRandom(new int[] {2}, germans, DiceType.TECH);
    randomStats.addRandom(3, germans, DiceType.BOMBING);

    final Map<GamePlayer, IntegerMap<Integer>> expected = new HashMap<>();
    expected.put(germans, IntegerMap.of(Map.of(2, 2)));
    expected.put(null, IntegerMap.of(Map.of(1, 1, 3, 1, 4, 1)));
    assertThat(randomStats.getRandomStats(6).getData()).isEqualTo(expected);
  }

  @Test
  void statsThatWereReturnedDoNotChangeWithTheNextRoll() {
    final GamePlayer italians = new GamePlayer("Italians", new GameData());
    final var randomStats = new RandomStats(mock(Messengers.class));
    randomStats.addRandom(new int[] {0, 0, 5}, italians, DiceType.COMBAT);

    final RandomStatsDetails returned = randomStats.getRandomStats(6);
    randomStats.addRandom(new int[] {5}, italians, DiceType.COMBAT);

    assertThat(returned.getData())
        .isEqualTo(Map.of(italians, new IntegerMap<>(Map.of(1, 2, 6, 1))));
  }
}
