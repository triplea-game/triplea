package games.strategy.engine.framework.message;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.framework.ServerGame;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

final class PlayerListingTest {
  private final GameData gameData = TestMapGameData.REVISED.getGameData();

  @ParameterizedTest
  @CsvSource({"false, 0", "true, 1"})
  void bidStepsWithoutBidAreOnlySkippedInANewGame(final boolean isStarted, final int maxRunCount) {
    gameData.getProperties().set("Germans bid", 0);
    gameData.getProperties().set(ServerGame.GAME_HAS_BEEN_SAVED_PROPERTY, isStarted);
    final Map<String, Boolean> enabledPlayers =
        gameData.getPlayerList().getPlayers().stream()
            .collect(Collectors.toMap(GamePlayer::getName, player -> true));

    new PlayerListing(enabledPlayers, Map.of(), "", "").doPreGameStartDataModifications(gameData);

    final GameStep bidPlacement =
        StreamSupport.stream(gameData.getSequence().spliterator(), false)
            .filter(step -> step.getName().equals("germanBidPlace"))
            .findAny()
            .orElseThrow();
    assertThat(bidPlacement.getMaxRunCount()).isEqualTo(maxRunCount);
  }
}
