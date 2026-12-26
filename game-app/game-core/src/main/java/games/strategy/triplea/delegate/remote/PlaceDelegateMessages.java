package games.strategy.triplea.delegate.remote;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.wire.ErrorResponse;
import games.strategy.net.Messengers;
import games.strategy.triplea.delegate.UndoablePlacement;
import games.strategy.triplea.delegate.data.PlaceableUnits;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Sends the calls of a player to a place delegate as messages. */
class PlaceDelegateMessages extends DelegateMessages implements IAbstractPlaceDelegate {
  PlaceDelegateMessages(
      final RemoteName delegate, final Messengers messengers, final GameData gameData) {
    super(delegate, messengers, gameData);
  }

  @Override
  public Optional<String> placeUnits(
      final Collection<Unit> units, final Territory at, final BidMode bidMode) {
    return Optional.ofNullable(
        ask(new PlaceUnitsRequest(units, at), ErrorResponse.TYPE).getError());
  }

  @Override
  public PlaceableUnits getPlaceableUnits(final Collection<Unit> units, final Territory at) {
    return ask(new GetPlaceableUnitsRequest(units, at), GetPlaceableUnitsResponse.TYPE)
        .getPlaceableUnits(getGameData());
  }

  @Override
  public Collection<Territory> getTerritoriesWhereAirCantLand() {
    return ask(new GetAirCantLandRequest(), IMoveDelegate.TerritoriesResponse.TYPE)
        .resolve(getGameData());
  }

  @Override
  public List<UndoablePlacement> getMovesMade() {
    return ask(new GetMovesMadeRequest(), GetMovesMadeResponse.TYPE)
        .getMovesMade(UndoablePlacement.class, getGameData());
  }

  @Override
  public String undoMove(final int moveIndex) {
    return ask(new UndoMoveRequest(moveIndex), ErrorResponse.TYPE).getError();
  }
}
