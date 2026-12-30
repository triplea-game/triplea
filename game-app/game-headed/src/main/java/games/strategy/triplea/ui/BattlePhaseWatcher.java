package games.strategy.triplea.ui;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameSequence;
import games.strategy.engine.data.GameStep;
import java.util.function.Predicate;

/**
 * Notices when the battle phase of a player at this computer is over, also when they had no battle
 * and the game went through the phase without waiting for them.
 */
final class BattlePhaseWatcher {
  private static final long NOT_STARTED = -1;

  private long lastPosition = NOT_STARTED;

  /** Whether any such phase ended since the last call. */
  boolean isAnyOver(final GameSequence sequence, final Predicate<GamePlayer> playsHere) {
    final int size = sequence.size();
    final long position = (long) sequence.getRound() * size + sequence.getStepIndex();
    final long first = Math.max(lastPosition, position - size);
    final boolean started = lastPosition != NOT_STARTED;
    lastPosition = position;
    if (!started) {
      return false;
    }
    for (long passed = first; passed < position; passed++) {
      final GameStep step = sequence.getStep((int) (passed % size));
      if (GameStep.isBattleStepName(step.getName()) && playsHere.test(step.getPlayerId())) {
        return true;
      }
    }
    return false;
  }
}
