package games.strategy.triplea.delegate.remote;

import games.strategy.engine.data.GameData;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.wire.AttachmentsResponse;
import games.strategy.engine.message.wire.VoidAck;
import games.strategy.net.Messengers;
import games.strategy.triplea.attachments.PoliticalActionAttachment;
import java.util.Collection;

/** Sends the calls of a player to the politics delegate as messages. */
class PoliticsDelegateMessages extends DelegateMessages implements IPoliticsDelegate {
  PoliticsDelegateMessages(
      final RemoteName delegate, final Messengers messengers, final GameData gameData) {
    super(delegate, messengers, gameData);
  }

  @Override
  public void attemptAction(final PoliticalActionAttachment actionChoice) {
    ask(new AttemptActionRequest(actionChoice), VoidAck.TYPE);
  }

  @Override
  public Collection<PoliticalActionAttachment> getValidActions() {
    return ask(new GetValidActionsRequest(), AttachmentsResponse.TYPE)
        .resolve(PoliticalActionAttachment.class, getGameData());
  }
}
