package games.strategy.triplea.delegate.remote;

import games.strategy.engine.data.GameData;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.wire.AttachmentsResponse;
import games.strategy.engine.message.wire.PlayerAttachmentRef;
import games.strategy.net.Messengers;
import games.strategy.triplea.attachments.UserActionAttachment;
import java.util.Collection;

/** Logic for performing user actions. */
public interface IUserActionDelegate extends IRemote {
  static void registerHandlers(final Messengers messengers, final GameData gameData) {
    messengers.registerAction(
        AttemptActionRequest.TYPE,
        (final AttemptActionRequest request, final IUserActionDelegate delegate) ->
            delegate.attemptAction(request.getActionChoice(gameData)));
    messengers.registerMessageHandler(
        GetValidActionsRequest.TYPE,
        (final GetValidActionsRequest request, final IUserActionDelegate delegate) ->
            new AttachmentsResponse(delegate.getValidActions()));
  }

  @RemoteActionCode(0)
  void attemptAction(UserActionAttachment actionChoice);

  class AttemptActionRequest implements GameMessage {
    public static final GameMessageType<AttemptActionRequest> TYPE =
        GameMessageType.of(
            "userAction.attemptActionRequest", SenderRule.ON_TURN, AttemptActionRequest.class);

    private final PlayerAttachmentRef actionChoice;

    public AttemptActionRequest(final UserActionAttachment actionChoice) {
      this.actionChoice = new PlayerAttachmentRef(actionChoice);
    }

    private UserActionAttachment getActionChoice(final GameData gameData) {
      return actionChoice.resolve(UserActionAttachment.class, gameData);
    }
  }

  @RemoteActionCode(7)
  Collection<UserActionAttachment> getValidActions();

  class GetValidActionsRequest implements GameMessage {
    public static final GameMessageType<GetValidActionsRequest> TYPE =
        GameMessageType.of(
            "userAction.getValidActionsRequest", SenderRule.ON_TURN, GetValidActionsRequest.class);
  }
}
