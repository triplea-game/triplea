package games.strategy.triplea.delegate.remote;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.wire.EntityRef;
import games.strategy.engine.message.wire.ErrorResponse;
import games.strategy.net.Messengers;
import games.strategy.triplea.delegate.UndoablePlacement;
import games.strategy.triplea.delegate.data.PlaceableUnits;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;
import org.triplea.java.RemoveOnNextMajorRelease;

/** Logic for placing units within a territory. */
public interface IAbstractPlaceDelegate extends IAbstractMoveDelegate<UndoablePlacement> {
  static void registerHandlers(final Messengers messengers, final GameData gameData) {
    messengers.registerMessageHandler(
        PlaceUnitsRequest.TYPE,
        (final PlaceUnitsRequest request, final IAbstractPlaceDelegate delegate) ->
            new ErrorResponse(
                delegate
                    .placeUnits(
                        EntityRef.resolveUnits(request.units, gameData),
                        request.at.resolveTerritory(gameData),
                        BidMode.NOT_BID)
                    .orElse(null)));
    messengers.registerMessageHandler(
        GetPlaceableUnitsRequest.TYPE,
        (final GetPlaceableUnitsRequest request, final IAbstractPlaceDelegate delegate) ->
            new GetPlaceableUnitsResponse(
                delegate.getPlaceableUnits(
                    EntityRef.resolveUnits(request.units, gameData),
                    request.at.resolveTerritory(gameData))));
    messengers.registerMessageHandler(
        GetAirCantLandRequest.TYPE,
        (final GetAirCantLandRequest request, final IAbstractPlaceDelegate delegate) ->
            IMoveDelegate.TerritoriesResponse.of(delegate.getTerritoriesWhereAirCantLand()));
  }

  /**
   * Places the specified units in the specified territory.
   *
   * @param units units to place.
   * @param at territory to place
   * @return an error code if the placement was not successful
   */
  @RemoteActionCode(13)
  Optional<String> placeUnits(Collection<Unit> units, Territory at, BidMode bidMode);

  class PlaceUnitsRequest implements GameMessage {
    public static final GameMessageType<PlaceUnitsRequest> TYPE =
        GameMessageType.of("place.placeUnitsRequest", SenderRule.ON_TURN, PlaceUnitsRequest.class);

    private final List<EntityRef> units;
    private final EntityRef at;

    public PlaceUnitsRequest(final Collection<Unit> units, final Territory at) {
      this.units = EntityRef.ofUnits(units);
      this.at = EntityRef.of(at);
    }
  }

  /** Convenience method for testing. Never called over the network. */
  default Optional<String> placeUnits(final Collection<Unit> units, final Territory at) {
    return placeUnits(units, at, BidMode.NOT_BID);
  }

  /** Indicates whether bidding is enabled during placement. No longer used. */
  @RemoveOnNextMajorRelease
  enum BidMode {
    BID,
    NOT_BID
  }

  /**
   * Query what units can be produced in a given territory. ProductionResponse may indicate an error
   * string that there can be no units placed in a given territory
   *
   * @param units place-able units
   * @param at referring territory
   * @return object that contains place-able units
   */
  @RemoteActionCode(6)
  PlaceableUnits getPlaceableUnits(Collection<Unit> units, Territory at);

  class GetPlaceableUnitsRequest implements GameMessage {
    public static final GameMessageType<GetPlaceableUnitsRequest> TYPE =
        GameMessageType.of(
            "place.getPlaceableUnitsRequest", SenderRule.ON_TURN, GetPlaceableUnitsRequest.class);

    private final List<EntityRef> units;
    private final EntityRef at;

    public GetPlaceableUnitsRequest(final Collection<Unit> units, final Territory at) {
      this.units = EntityRef.ofUnits(units);
      this.at = EntityRef.of(at);
    }
  }

  class GetPlaceableUnitsResponse implements GameMessage {
    public static final GameMessageType<GetPlaceableUnitsResponse> TYPE =
        GameMessageType.of(
            "place.getPlaceableUnitsResponse", SenderRule.REPLY, GetPlaceableUnitsResponse.class);

    @Nullable private final String error;
    private final List<EntityRef> units;
    private final int maxUnits;

    GetPlaceableUnitsResponse(final PlaceableUnits placeableUnits) {
      this.error = placeableUnits.getErrorMessage();
      this.units = EntityRef.ofUnits(placeableUnits.getUnits());
      this.maxUnits = placeableUnits.getMaxUnits();
    }

    public PlaceableUnits getPlaceableUnits(final GameData gameData) {
      return error == null
          ? new PlaceableUnits(EntityRef.resolveUnits(units, gameData), maxUnits)
          : new PlaceableUnits(error);
    }
  }

  /**
   * Get what air units must move before the end of the players turn.
   *
   * @return a list of Territories with air units that must move
   */
  @RemoteActionCode(9)
  Collection<Territory> getTerritoriesWhereAirCantLand();

  class GetAirCantLandRequest implements GameMessage {
    public static final GameMessageType<GetAirCantLandRequest> TYPE =
        GameMessageType.of(
            "place.getAirCantLandRequest", SenderRule.ON_TURN, GetAirCantLandRequest.class);
  }

  @RemoteActionCode(17)
  @Override
  @Nullable
  String undoMove(int moveIndex);
}
