package games.strategy.triplea.ai;

import java.util.concurrent.CountDownLatch;
import lombok.experimental.UtilityClass;
import org.triplea.java.Interruptibles;

/** Lets a human hold all AI players on this computer, eg: to look at the map during their turn. */
@UtilityClass
public class AiPause {
  private static volatile CountDownLatch resumed = new CountDownLatch(0);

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

  /** Blocks the calling AI while the AIs are paused. */
  static void awaitResumed() {
    Interruptibles.await(resumed);
  }
}
