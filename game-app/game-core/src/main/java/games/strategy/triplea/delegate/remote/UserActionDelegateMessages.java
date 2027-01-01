package games.strategy.triplea.delegate.remote;

import games.strategy.engine.data.GameData;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.wire.AttachmentsResponse;
import games.strategy.engine.message.wire.VoidAck;
import games.strategy.net.Messengers;
import games.strategy.triplea.attachments.UserActionAttachment;
import java.util.Collection;

/** Sends the calls of a player to the user action delegate as messages. */
class UserActionDelegateMessages extends DelegateMessages implements IUserActionDelegate {
  UserActionDelegateMessages(
      final RemoteName delegate, final Messengers messengers, final GameData gameData) {
    super(delegate, messengers, gameData);
  }

  @Override
  public void attemptAction(final UserActionAttachment actionChoice) {
    ask(new AttemptActionRequest(actionChoice), VoidAck.TYPE);
  }

  @Override
  public Collection<UserActionAttachment> getValidActions() {
    return ask(new GetValidActionsRequest(), AttachmentsResponse.TYPE)
        .resolve(UserActionAttachment.class, getGameData());
  }
}
