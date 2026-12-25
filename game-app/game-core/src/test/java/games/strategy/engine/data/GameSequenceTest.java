package games.strategy.engine.data;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.delegate.IDelegate;
import games.strategy.triplea.delegate.TestDelegate;
import java.util.Properties;
import javax.annotation.Nullable;
import org.jetbrains.annotations.NonNls;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

final class GameSequenceTest {
  @Nested
  final class SetRoundAndStepTest {
    @NonNls private static final String GAME_STEP_NAME = "gameStep";
    @NonNls private static final String OTHER_GAME_STEP_NAME = "otherGameStep";

    private final GameData gameData = new GameData();
    private final GamePlayer player = new GamePlayer("player", gameData);
    private final GameSequence gameSequence = new GameSequence(gameData);

    private GameStep newGameStep(final String displayName, final @Nullable GamePlayer player) {
      return newGameStep("stepName", displayName, player);
    }

    private GameStep newNamedGameStep(final String name) {
      return newGameStep(name, GAME_STEP_NAME, player);
    }

    private GameStep newGameStep(
        final String name, final String displayName, final @Nullable GamePlayer player) {
      final IDelegate delegate = new TestDelegate();
      delegate.initialize("delegateName", "delegateDisplayName");
      return new GameStep(name, displayName, player, delegate, gameData, new Properties());
    }

    @Test
    void stepNameTellsStepsWithTheSameDisplayNameApart() {
      gameSequence.addStep(newNamedGameStep("combatMove"));
      gameSequence.addStep(newNamedGameStep("nonCombatMove"));

      gameSequence.setRoundAndStep(3, "nonCombatMove", GAME_STEP_NAME, player);

      assertThat(gameSequence.getRound()).isEqualTo(3);
      assertThat(gameSequence.getStepIndex()).isEqualTo(1);
    }

    @Test
    void unknownStepNameFallsBackToDisplayName() {
      gameSequence.addStep(newGameStep(OTHER_GAME_STEP_NAME, player));
      gameSequence.addStep(newGameStep(GAME_STEP_NAME, player));

      gameSequence.setRoundAndStep(3, "unknown", GAME_STEP_NAME, player);

      assertThat(gameSequence.getRound()).isEqualTo(3);
      assertThat(gameSequence.getStepIndex()).isEqualTo(1);
    }

    @Test
    void shouldSetRound() {
      gameSequence.addStep(newGameStep(GAME_STEP_NAME, player));

      final int round = 42;
      gameSequence.setRoundAndStep(round, null, null);

      assertThat(gameSequence.getRound()).isEqualTo(round);
    }

    @Test
    void shouldSetStepIndexWhenPlayerIsNullAndStepExists() {
      gameSequence.addStep(newGameStep(GAME_STEP_NAME, null));
      gameSequence.addStep(newGameStep(OTHER_GAME_STEP_NAME, null));

      gameSequence.setRoundAndStep(1, OTHER_GAME_STEP_NAME, null);

      assertThat(gameSequence.getStepIndex()).isEqualTo(1);
    }

    @Test
    void shouldSetStepIndexToZeroWhenPlayerIsNullAndStepNotExists() {
      gameSequence.addStep(newGameStep(GAME_STEP_NAME, null));

      gameSequence.setRoundAndStep(1, OTHER_GAME_STEP_NAME, null);

      assertThat(gameSequence.getStepIndex()).isEqualTo(0);
    }

    @Test
    void shouldSetStepIndexWhenPlayerIsNotNullAndStepExists() {
      gameSequence.addStep(newGameStep(GAME_STEP_NAME, player));
      gameSequence.addStep(newGameStep(OTHER_GAME_STEP_NAME, player));

      gameSequence.setRoundAndStep(1, OTHER_GAME_STEP_NAME, player);

      assertThat(gameSequence.getStepIndex()).isEqualTo(1);
    }

    @Test
    void shouldSetStepIndexToZeroWhenPlayerIsNotNullAndStepNotExists() {
      gameSequence.addStep(newGameStep(GAME_STEP_NAME, player));

      gameSequence.setRoundAndStep(1, GAME_STEP_NAME, player);

      assertThat(gameSequence.getStepIndex()).isEqualTo(0);
    }
  }
}
