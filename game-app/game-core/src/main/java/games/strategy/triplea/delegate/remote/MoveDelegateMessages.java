package games.strategy.triplea.delegate.remote;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Territory;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.wire.EntityRef;
import games.strategy.engine.message.wire.ErrorResponse;
import games.strategy.net.Messengers;
import games.strategy.triplea.delegate.UndoableMove;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Sends the calls of a player to a move delegate as messages. */
class MoveDelegateMessages extends ForumPosterMessages implements IMoveDelegate {
  MoveDelegateMessages(
      final RemoteName delegate, final Messengers messengers, final GameData gameData) {
    super(delegate, messengers, gameData);
  }

  @Override
  public Optional<String> performMove(final MoveDescription move) {
    return Optional.ofNullable(ask(new PerformMoveRequest(move), ErrorResponse.TYPE).getError());
  }

  @Override
  public Collection<Territory> getTerritoriesWhereAirCantLand(final GamePlayer player) {
    return askForTerritories(new GetAirCantLandRequest(EntityRef.of(player)));
  }

  @Override
  public Collection<Territory> getTerritoriesWhereAirCantLand() {
    return askForTerritories(new GetAirCantLandRequest(null));
  }

  @Override
  public Collection<Territory> getTerritoriesWhereUnitsCantFight() {
    return askForTerritories(new GetUnitsCantFightRequest());
  }

  private Collection<Territory> askForTerritories(final GameMessage request) {
    return ask(request, TerritoriesResponse.TYPE).resolve(getGameData());
  }

  @Override
  public List<UndoableMove> getMovesMade() {
    return ask(new GetMovesMadeRequest(), GetMovesMadeResponse.TYPE)
        .getMovesMade(UndoableMove.class, getGameData());
  }

  @Override
  public String undoMove(final int moveIndex) {
    return ask(new UndoMoveRequest(moveIndex), ErrorResponse.TYPE).getError();
  }
}
