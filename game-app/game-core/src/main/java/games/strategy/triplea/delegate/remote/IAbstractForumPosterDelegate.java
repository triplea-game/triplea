package games.strategy.triplea.delegate.remote;

import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.wire.BooleanResponse;
import games.strategy.net.Messengers;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.triplea.java.StringUtils;

/**
 * Logic for posting a save game to a forum. Supplements other game logic at points where it makes
 * sense to record a save game (e.g. at the end of a game turn).
 */
public interface IAbstractForumPosterDelegate extends IRemote {
  static void registerHandlers(final Messengers messengers) {
    messengers.registerMessageHandler(
        GetHasPostedTurnSummaryRequest.TYPE,
        (final GetHasPostedTurnSummaryRequest request,
            final IAbstractForumPosterDelegate delegate) ->
            new BooleanResponse(delegate.getHasPostedTurnSummary()));
    messengers.registerAction(
        RecordTurnSummaryRequest.TYPE,
        (final RecordTurnSummaryRequest request, final IAbstractForumPosterDelegate delegate) ->
            delegate.recordTurnSummary(request.getEvents()));
    messengers.registerAction(
        SetHasPostedTurnSummaryRequest.TYPE,
        (final SetHasPostedTurnSummaryRequest request,
            final IAbstractForumPosterDelegate delegate) ->
            delegate.setHasPostedTurnSummary(request.isHasPostedTurnSummary()));
  }

  /** Adds what became of posting a turn summary to the history, one event per text. */
  @RemoteActionCode(20)
  void recordTurnSummary(List<String> events);

  /** The player's own node has done the posting, as the save and the account are there. */
  @AllArgsConstructor
  class RecordTurnSummaryRequest implements GameMessage {
    public static final GameMessageType<RecordTurnSummaryRequest> TYPE =
        GameMessageType.of(
            "forumPoster.recordTurnSummaryRequest",
            SenderRule.ON_TURN,
            RecordTurnSummaryRequest.class);

    /** Posting to a forum and by email leads to two events. */
    private static final int MAX_EVENTS = 10;

    /** Leaves room for the recipients of an email. */
    private static final int MAX_LENGTH = 2000;

    private final List<String> events;

    public List<String> getEvents() {
      return events.stream()
          .limit(MAX_EVENTS)
          .map(event -> StringUtils.truncate(event, MAX_LENGTH))
          .toList();
    }
  }

  @RemoteActionCode(12)
  void setHasPostedTurnSummary(boolean hasPostedTurnSummary);

  @AllArgsConstructor
  class SetHasPostedTurnSummaryRequest implements GameMessage {
    public static final GameMessageType<SetHasPostedTurnSummaryRequest> TYPE =
        GameMessageType.of(
            "forumPoster.setHasPostedTurnSummaryRequest",
            SenderRule.ON_TURN,
            SetHasPostedTurnSummaryRequest.class);

    @Getter private final boolean hasPostedTurnSummary;
  }

  @RemoteActionCode(4)
  boolean getHasPostedTurnSummary();

  class GetHasPostedTurnSummaryRequest implements GameMessage {
    public static final GameMessageType<GetHasPostedTurnSummaryRequest> TYPE =
        GameMessageType.of(
            "forumPoster.getHasPostedTurnSummaryRequest",
            SenderRule.ON_TURN,
            GetHasPostedTurnSummaryRequest.class);
  }
}
