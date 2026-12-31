package games.strategy.triplea.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.player.PlayerBridge;
import games.strategy.triplea.ai.weak.WeakAi;
import games.strategy.triplea.delegate.data.BattleListing;
import games.strategy.triplea.delegate.remote.IBattleDelegate;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class AiPauseTest extends AbstractClientSettingTestCase {

  @AfterEach
  void resume() {
    AiPause.stopGame();
    AiPause.setBattleOfPlayer(null);
    AiPause.setWatchedBattle(null);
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

  @Test
  void aSkippedBattleGoesOnAtOnceButTheNextOneIsShown() throws InterruptedException {
    ClientSetting.aiCombatStepPauseDuration.setValue(60_000);
    final UUID battle = UUID.randomUUID();
    AiPause.setWatchedBattle(battle);
    final Thread waiting = startConfirmingLosses(battle);

    AiPause.skipBattle(battle);

    assertThat(waiting.join(Duration.ofSeconds(10))).as("waited already").isTrue();
    assertThat(startConfirmingLosses(battle).join(Duration.ofSeconds(10))).isTrue();

    final UUID next = UUID.randomUUID();
    AiPause.setWatchedBattle(next);
    AiPause.skipBattle(battle);
    final Thread shown = startConfirmingLosses(next);
    assertThat(shown.join(Duration.ofMillis(200))).isFalse();
    shown.interrupt();
  }

  @Test
  void theResultOfAWatchedBattleIsShownBeforeTheNextOne() {
    ClientSetting.aiCombatStepPauseDuration.setValue(1);
    AiPause.setWatchedBattle(UUID.randomUUID());

    final long start = System.nanoTime();
    AiPause.pauseAfterBattle();
    final long shown = System.nanoTime();
    AiPause.pauseAfterBattle();
    final long nothingToShow = System.nanoTime();

    assertThat(Duration.ofNanos(shown - start)).isGreaterThan(Duration.ofSeconds(1));
    assertThat(Duration.ofNanos(nothingToShow - shown)).isLessThan(Duration.ofSeconds(1));
  }

  @Test
  void theResultOfABattleFoughtAsThePhaseBeganIsShownToo() {
    ClientSetting.aiCombatStepPauseDuration.setValue(1);
    AiPause.setWatchedBattle(UUID.randomUUID());
    final IBattleDelegate delegate = mock(IBattleDelegate.class);
    when(delegate.getBattleListing()).thenReturn(new BattleListing(Set.of(), battle -> List.of()));

    final long start = System.nanoTime();
    newAi().battle(delegate);

    assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThan(Duration.ofSeconds(1));
  }

  @Test
  void resumingDoesNotEndTheWaitForAPlayerWhoLooksBack() {
    AiPause.setLookingBack(true);
    AiPause.pause();

    AiPause.resume();
    assertThat(AiPause.isPaused()).isTrue();

    AiPause.setLookingBack(false);
    assertThat(AiPause.isPaused()).isFalse();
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
