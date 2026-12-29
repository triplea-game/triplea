package games.strategy.triplea.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.player.PlayerBridge;
import games.strategy.triplea.ai.weak.WeakAi;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class AiPauseTest extends AbstractClientSettingTestCase {

  @AfterEach
  void resume() {
    AiPause.resume();
    AiPause.setBattleOfPlayer(null);
  }

  @Test
  void pausedAiWaitsAtTheStartOfItsPhaseUntilResumed() throws InterruptedException {
    AiPause.pause();
    final Thread aiTurn = startEndTurnPhase(newAi());

    assertThat(aiTurn.join(Duration.ofMillis(200))).as("ended while paused").isFalse();

    AiPause.resume();

    assertThat(aiTurn.join(Duration.ofSeconds(10))).as("ended after resuming").isTrue();
  }

  @Test
  void stoppingTheGameReleasesPausedAi() throws InterruptedException {
    final WeakAi ai = newAi();
    AiPause.pause();
    final Thread aiTurn = startEndTurnPhase(ai);

    ai.stopGame();

    assertThat(aiTurn.join(Duration.ofSeconds(10))).as("ended after the stop").isTrue();
    assertThat(AiPause.isPaused()).as("next game starts paused").isFalse();
  }

  @Test
  void onlyBattlesThePlayerWatchesPauseAfterTheLossesOfTheAi() throws InterruptedException {
    ClientSetting.aiCombatStepPauseDuration.setValue(60_000);
    final UUID battleOfPlayer = UUID.randomUUID();
    AiPause.setBattleOfPlayer(battleOfPlayer);

    final Thread own = startConfirmingLosses(battleOfPlayer);
    final Thread watched = startConfirmingLosses(UUID.randomUUID());

    assertThat(own.join(Duration.ofSeconds(10))).as("went on in their own battle").isTrue();
    assertThat(watched.join(Duration.ofMillis(200))).as("went on while they watch").isFalse();
    watched.interrupt();
  }

  private static Thread startConfirmingLosses(final UUID battleId) {
    final WeakAi ai = newAi();
    return Thread.ofPlatform().daemon().start(() -> ai.confirmOwnCasualties(battleId, ""));
  }

  private static WeakAi newAi() {
    final WeakAi ai = new WeakAi("Red");
    ai.initialize(mock(PlayerBridge.class), mock(GamePlayer.class));
    return ai;
  }

  private static Thread startEndTurnPhase(final WeakAi ai) {
    return Thread.ofPlatform().daemon().start(() -> ai.start("redEndTurn"));
  }
}
