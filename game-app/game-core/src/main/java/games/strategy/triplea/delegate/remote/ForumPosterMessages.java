package games.strategy.triplea.delegate.remote;

import games.strategy.engine.data.GameData;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.wire.BooleanResponse;
import games.strategy.engine.message.wire.VoidAck;
import games.strategy.net.Messengers;
import java.util.List;

/** Sends what a player tells about the summary of a turn as messages. */
class ForumPosterMessages extends DelegateMessages implements IAbstractForumPosterDelegate {
  ForumPosterMessages(
      final RemoteName delegate, final Messengers messengers, final GameData gameData) {
    super(delegate, messengers, gameData);
  }

  @Override
  public void recordTurnSummary(final List<String> events) {
    ask(new RecordTurnSummaryRequest(events), VoidAck.TYPE);
  }

  @Override
  public void setHasPostedTurnSummary(final boolean hasPostedTurnSummary) {
    ask(new SetHasPostedTurnSummaryRequest(hasPostedTurnSummary), VoidAck.TYPE);
  }

  @Override
  public boolean getHasPostedTurnSummary() {
    return ask(new GetHasPostedTurnSummaryRequest(), BooleanResponse.TYPE).isValue();
  }
}
