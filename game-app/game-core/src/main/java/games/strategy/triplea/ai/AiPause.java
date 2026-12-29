package games.strategy.triplea.ai;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import javax.annotation.Nullable;
import lombok.experimental.UtilityClass;
import org.triplea.java.Interruptibles;

/** Lets a human hold all AI players on this computer, eg: to look at the map during their turn. */
@UtilityClass
public class AiPause {
  private static volatile CountDownLatch resumed = new CountDownLatch(0);
  private static volatile @Nullable UUID battleOfPlayer;

  public static synchronized void pause() {
    if (!isPaused()) {
      resumed = new CountDownLatch(1);
    }
  }

  public static synchronized void resume() {
    resumed.countDown();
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

  /** Blocks the calling AI while the AIs are paused. */
  static void awaitResumed() {
    Interruptibles.await(resumed);
  }
}
