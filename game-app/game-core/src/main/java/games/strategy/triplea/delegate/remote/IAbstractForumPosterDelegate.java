package games.strategy.triplea.delegate.remote;

import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.RemoteActionCode;
import java.util.List;

/**
 * Logic for posting a save game to a forum. Supplements other game logic at points where it makes
 * sense to record a save game (e.g. at the end of a game turn).
 */
public interface IAbstractForumPosterDelegate extends IRemote {
  /** Adds what became of posting a turn summary to the history, one event per text. */
  @RemoteActionCode(20)
  void recordTurnSummary(List<String> events);

  @RemoteActionCode(12)
  void setHasPostedTurnSummary(boolean hasPostedTurnSummary);

  @RemoteActionCode(4)
  boolean getHasPostedTurnSummary();
}
