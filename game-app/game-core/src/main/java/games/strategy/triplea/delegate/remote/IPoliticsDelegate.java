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
import games.strategy.triplea.attachments.PoliticalActionAttachment;
import java.util.Collection;

/** Logic for performing political actions. */
public interface IPoliticsDelegate extends IRemote {
  static void registerHandlers(final Messengers messengers, final GameData gameData) {
    messengers.registerAction(
        AttemptActionRequest.TYPE,
        (final AttemptActionRequest request, final IPoliticsDelegate delegate) ->
            delegate.attemptAction(request.getActionChoice(gameData)));
    messengers.registerMessageHandler(
        GetValidActionsRequest.TYPE,
        (final GetValidActionsRequest request, final IPoliticsDelegate delegate) ->
            new AttachmentsResponse(delegate.getValidActions()));
  }

  @RemoteActionCode(0)
  void attemptAction(PoliticalActionAttachment actionChoice);

  class AttemptActionRequest implements GameMessage {
    public static final GameMessageType<AttemptActionRequest> TYPE =
        GameMessageType.of(
            "politics.attemptActionRequest", SenderRule.ON_TURN, AttemptActionRequest.class);

    private final PlayerAttachmentRef actionChoice;

    public AttemptActionRequest(final PoliticalActionAttachment actionChoice) {
      this.actionChoice = new PlayerAttachmentRef(actionChoice);
    }

    private PoliticalActionAttachment getActionChoice(final GameData gameData) {
      return actionChoice.resolve(PoliticalActionAttachment.class, gameData);
    }
  }

  @RemoteActionCode(7)
  Collection<PoliticalActionAttachment> getValidActions();

  class GetValidActionsRequest implements GameMessage {
    public static final GameMessageType<GetValidActionsRequest> TYPE =
        GameMessageType.of(
            "politics.getValidActionsRequest", SenderRule.ON_TURN, GetValidActionsRequest.class);
  }
}
