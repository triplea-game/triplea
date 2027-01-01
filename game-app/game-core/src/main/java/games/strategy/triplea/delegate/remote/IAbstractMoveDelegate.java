package games.strategy.triplea.delegate.remote;

import games.strategy.engine.data.GameData;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.wire.ErrorResponse;
import games.strategy.net.Messengers;
import games.strategy.triplea.delegate.AbstractUndoableMove;
import games.strategy.triplea.delegate.MadeMove;
import java.util.List;
import javax.annotation.Nullable;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * Remote interface for MoveDelegate and PlaceDelegate.
 *
 * @param <T> The type of the move (typically {@code UndoableMove} or {@code UndoablePlacement}).
 */
public interface IAbstractMoveDelegate<T extends AbstractUndoableMove> extends IRemote {
  static void registerHandlers(final Messengers messengers) {
    messengers.registerMessageHandler(
        GetMovesMadeRequest.TYPE,
        (final GetMovesMadeRequest request, final IAbstractMoveDelegate<?> delegate) ->
            new GetMovesMadeResponse(delegate.getMovesMade()));
    messengers.registerMessageHandler(
        UndoMoveRequest.TYPE,
        (final UndoMoveRequest request, final IAbstractMoveDelegate<?> delegate) ->
            new ErrorResponse(delegate.undoMove(request.getMoveIndex())));
  }

  /**
   * Get the moves already made.
   *
   * @return A list of moves already made.
   */
  @RemoteActionCode(4)
  List<T> getMovesMade();

  class GetMovesMadeRequest implements GameMessage {
    public static final GameMessageType<GetMovesMadeRequest> TYPE =
        GameMessageType.of(
            "undo.getMovesMadeRequest", SenderRule.ON_TURN, GetMovesMadeRequest.class);
  }

  class GetMovesMadeResponse implements GameMessage {
    public static final GameMessageType<GetMovesMadeResponse> TYPE =
        GameMessageType.of(
            "undo.getMovesMadeResponse", SenderRule.REPLY, GetMovesMadeResponse.class);

    private final List<MadeMove> movesMade;

    GetMovesMadeResponse(final List<? extends AbstractUndoableMove> movesMade) {
      this.movesMade = movesMade.stream().map(MadeMove::new).toList();
    }

    public <M extends AbstractUndoableMove> List<M> getMovesMade(
        final Class<M> type, final GameData gameData) {
      return MadeMove.resolveAll(movesMade, gameData).stream().map(type::cast).toList();
    }
  }

  /**
   * Undoes the move at the specified index.
   *
   * @param moveIndex - an index in the list getMovesMade.
   * @return an error string if the move could not be undone, null otherwise
   */
  @RemoteActionCode(12)
  @Nullable
  String undoMove(int moveIndex);

  @AllArgsConstructor
  class UndoMoveRequest implements GameMessage {
    public static final GameMessageType<UndoMoveRequest> TYPE =
        GameMessageType.of("undo.undoMoveRequest", SenderRule.ON_TURN, UndoMoveRequest.class);

    @Getter private final int moveIndex;
  }
}
