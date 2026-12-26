package games.strategy.engine.random;

import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import games.strategy.engine.data.GameData;
import games.strategy.engine.random.IRandomStats.DiceType;
import games.strategy.engine.random.IRandomStats.GetRandomStatsResponse;
import games.strategy.net.Messengers;
import games.strategy.triplea.xml.TestMapGameData;
import org.junit.jupiter.api.Test;

class GetRandomStatsResponseTest {
  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final RandomStats randomStats = new RandomStats(mock(Messengers.class));

  @Test
  void receiverWorksOutTheSameStatistics() {
    randomStats.addRandom(new int[] {0, 0, 5}, germans(gameData), DiceType.COMBAT);
    randomStats.addRandom(new int[] {3}, british(gameData), DiceType.COMBAT);
    randomStats.addRandom(new int[] {2, 4}, null, DiceType.TECH);

    final RandomStatsDetails received = sendAsJson(randomStats.getRandomStats(6));

    assertThat(received).usingRecursiveComparison().isEqualTo(randomStats.getRandomStats(6));
    assertThat(received.getAllStatsString())
        .contains("Total rolls : 6", "Null / Other", "Germans Combat", "British Combat");
  }

  @Test
  void nothingRolledYet() {
    assertThat(sendAsJson(randomStats.getRandomStats(6)).getAllStatsString()).isEmpty();
  }

  private RandomStatsDetails sendAsJson(final RandomStatsDetails stats) {
    return new GetRandomStatsResponse(stats)
        .toEnvelope()
        .getPayload(GetRandomStatsResponse.class)
        .getRandomStats(gameData);
  }
}
