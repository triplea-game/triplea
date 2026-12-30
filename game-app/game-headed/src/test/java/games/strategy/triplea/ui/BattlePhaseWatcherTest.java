package games.strategy.triplea.ui;

import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameSequence;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

class BattlePhaseWatcherTest {
  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final GameSequence sequence = gameData.getSequence();
  private final BattlePhaseWatcher watcher = new BattlePhaseWatcher();

  @Test
  void onlyTheEndOfABattlePhaseOfAPlayerHereCounts() {
    final Predicate<GamePlayer> playsHere = russians(gameData)::equals;
    assertThat(stepsAtWhichAPhaseIsOver(playsHere)).containsExactly("russianNonCombatMove");
    assertThat(stepsAtWhichAPhaseIsOver(playsHere)).containsExactly("russianNonCombatMove");
  }

  @Test
  void eachPlayerHereCounts() {
    assertThat(
            stepsAtWhichAPhaseIsOver(
                player -> List.of(russians(gameData), germans(gameData)).contains(player)))
        .containsExactly("russianNonCombatMove", "germanNonCombatMove");
  }

  @Test
  void noPhaseIsOverWhenOnlyAisPlay() {
    assertThat(stepsAtWhichAPhaseIsOver(player -> false)).isEmpty();
  }

  @Test
  void aPhaseThatWentByUnseenCounts() {
    final Predicate<GamePlayer> playsHere = russians(gameData)::equals;
    watcher.isAnyOver(sequence, playsHere);
    while (!sequence.getStep().getName().equals("germanCombatMove")) {
      sequence.next();
    }

    assertThat(watcher.isAnyOver(sequence, playsHere)).isTrue();
    assertThat(watcher.isAnyOver(sequence, playsHere)).isFalse();
  }

  private List<String> stepsAtWhichAPhaseIsOver(final Predicate<GamePlayer> playsHere) {
    final List<String> over = new ArrayList<>();
    for (int i = 0; i < sequence.size(); i++) {
      if (watcher.isAnyOver(sequence, playsHere)) {
        over.add(sequence.getStep().getName());
      }
      sequence.next();
    }
    return over;
  }
}
