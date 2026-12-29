package games.strategy.triplea.ai;

import games.strategy.triplea.settings.ClientSetting;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nullable;
import lombok.experimental.UtilityClass;
import org.triplea.java.Interruptibles;

/** Lets a human hold all AI players on this computer, eg: to look at the map during their turn. */
@UtilityClass
public class AiPause {
  // the last dice land, and the card folds to its result
  private static final int RESULT_SHOWN_MS = 1500;

  private static volatile CountDownLatch resumed = new CountDownLatch(0);
  private static boolean pausedByPlayer;
  private static boolean lookingBack;
  private static volatile @Nullable UUID battleOfPlayer;
  private static volatile @Nullable WatchedBattle watchedBattle;

  private record WatchedBattle(UUID id, CountDownLatch skipped) {}

  public static synchronized void pause() {
    pausedByPlayer = true;
    updatePaused();
  }

  public static synchronized void resume() {
    pausedByPlayer = false;
    updatePaused();
  }

  /** Also holds the AIs while the player looks back at an earlier moment of their battles. */
  public static synchronized void setLookingBack(final boolean lookingBack) {
    AiPause.lookingBack = lookingBack;
    updatePaused();
  }

  static synchronized void stopGame() {
    pausedByPlayer = false;
    lookingBack = false;
    updatePaused();
  }

  private static void updatePaused() {
    if (!pausedByPlayer && !lookingBack) {
      resumed.countDown();
    } else if (!isPaused()) {
      resumed = new CountDownLatch(1);
    }
  }

  public static boolean isPaused() {
    return resumed.getCount() > 0;
  }

  /**
   * A player on this computer fights in this battle, or in none, and sees what the AI does before
   * the battle goes on, so the AI doesn't have to pause for them to follow it.
   */
  public static void setBattleOfPlayer(final @Nullable UUID battleId) {
    battleOfPlayer = battleId;
  }

  static boolean isBattleOfPlayer(final UUID battleId) {
    return battleOfPlayer != null && battleOfPlayer.equals(battleId);
  }

  /** The battle between others that the player sees on a card, or none. */
  public static synchronized void setWatchedBattle(final @Nullable UUID battleId) {
    watchedBattle = battleId == null ? null : new WatchedBattle(battleId, new CountDownLatch(1));
  }

  /** The AIs no longer pause in this battle, or else no longer show its result. */
  public static synchronized void skipBattle(final UUID battleId) {
    if (watchedBattle != null && watchedBattle.id().equals(battleId)) {
      watchedBattle.skipped().countDown();
    }
  }

  static void pauseInBattle(final UUID battleId) {
    final WatchedBattle watched = watchedBattle;
    final int pause = ClientSetting.aiCombatStepPauseDuration.getValueOrThrow();
    if (watched != null && watched.id().equals(battleId)) {
      sleepUnlessSkipped(watched, pause);
    } else {
      Interruptibles.sleep(pause);
    }
    awaitResumed();
  }

  /** Lets the player see how the battle ended before the map moves on to the next one. */
  static void pauseAfterBattle() {
    final WatchedBattle watched = watchedBattle;
    if (watched != null) {
      final WatchedBattle result = new WatchedBattle(watched.id(), new CountDownLatch(1));
      watchedBattle = result;
      // who wants no pauses at all doesn't watch
      if (ClientSetting.aiCombatStepPauseDuration.getValueOrThrow() > 0) {
        sleepUnlessSkipped(result, RESULT_SHOWN_MS);
      }
      watchedBattle = null;
    }
    awaitResumed();
  }

  private static void sleepUnlessSkipped(final WatchedBattle battle, final int millis) {
    Interruptibles.await(() -> battle.skipped().await(millis, TimeUnit.MILLISECONDS));
  }

  /** Blocks the calling AI while the AIs are paused. */
  static void awaitResumed() {
    Interruptibles.await(resumed);
  }
}
