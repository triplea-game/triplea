package games.strategy.triplea.delegate.remote;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.wire.EntityRef;
import games.strategy.engine.message.wire.ErrorResponse;
import games.strategy.engine.message.wire.UnitDependents;
import games.strategy.net.Messengers;
import games.strategy.triplea.delegate.UndoableMove;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.annotation.Nullable;
import lombok.AllArgsConstructor;

/** Remote interface for MoveDelegate. */
public interface IMoveDelegate
    extends IAbstractMoveDelegate<UndoableMove>, IAbstractForumPosterDelegate {
  static void registerHandlers(final Messengers messengers, final GameData gameData) {
    messengers.registerMessageHandler(
        PerformMoveRequest.TYPE,
        (final PerformMoveRequest request, final IMoveDelegate delegate) ->
            new ErrorResponse(delegate.performMove(request.getMove(gameData)).orElse(null)));
    messengers.registerMessageHandler(
        GetAirCantLandRequest.TYPE,
        (final GetAirCantLandRequest request, final IMoveDelegate delegate) ->
            TerritoriesResponse.of(
                request.player == null
                    ? delegate.getTerritoriesWhereAirCantLand()
                    : delegate.getTerritoriesWhereAirCantLand(
                        request.player.resolvePlayer(gameData))));
    messengers.registerMessageHandler(
        GetUnitsCantFightRequest.TYPE,
        (final GetUnitsCantFightRequest request, final IMoveDelegate delegate) ->
            TerritoriesResponse.of(delegate.getTerritoriesWhereUnitsCantFight()));
  }

  /**
   * Performs the specified move.
   *
   * @param move - the move to perform.
   * @return an error message if the move can't be made, null otherwise
   */
  @RemoteActionCode(13)
  Optional<String> performMove(MoveDescription move);

  class PerformMoveRequest implements GameMessage {
    public static final GameMessageType<PerformMoveRequest> TYPE =
        GameMessageType.of("move.performMoveRequest", SenderRule.ON_TURN, PerformMoveRequest.class);

    private final List<EntityRef> units;
    private final List<EntityRef> route;
    private final List<UnitDependents> seaTransports;
    private final List<UnitDependents> airTransports;

    public PerformMoveRequest(final MoveDescription move) {
      this.units = EntityRef.ofUnits(move.getUnits());
      this.route = EntityRef.ofTerritories(move.getRoute().getAllTerritories());
      final Map<Unit, List<Unit>> cargoBySeaTransport = new LinkedHashMap<>();
      move.getUnitsToSeaTransports()
          .forEach(
              (unit, transport) ->
                  cargoBySeaTransport.computeIfAbsent(transport, t -> new ArrayList<>()).add(unit));
      this.seaTransports = UnitDependents.of(cargoBySeaTransport);
      this.airTransports = UnitDependents.of(move.getAirTransportsDependents());
    }

    private MoveDescription getMove(final GameData gameData) {
      final Map<Unit, Unit> unitsToSeaTransports = new HashMap<>();
      UnitDependents.resolve(seaTransports, gameData)
          .forEach(
              (transport, cargo) ->
                  cargo.forEach(unit -> unitsToSeaTransports.put(unit, transport)));
      return new MoveDescription(
          EntityRef.resolveUnits(units, gameData),
          new Route(EntityRef.resolveTerritories(route, gameData)),
          unitsToSeaTransports,
          UnitDependents.resolve(airTransports, gameData));
    }
  }

  /**
   * Get what air units must move before the end of the players turn.
   *
   * @param player referring player ID
   * @return a list of territories with air units that must move of player ID
   */
  @RemoteActionCode(9)
  Collection<Territory> getTerritoriesWhereAirCantLand(GamePlayer player);

  @RemoteActionCode(8)
  Collection<Territory> getTerritoriesWhereAirCantLand();

  @AllArgsConstructor
  class GetAirCantLandRequest implements GameMessage {
    public static final GameMessageType<GetAirCantLandRequest> TYPE =
        GameMessageType.of(
            "move.getAirCantLandRequest", SenderRule.ON_TURN, GetAirCantLandRequest.class);

    /** Null for the player whose step it is. */
    @Nullable private final EntityRef player;
  }

  /**
   * Get what units must have combat ability.
   *
   * @return a list of Territories with units that can't fight
   */
  @RemoteActionCode(10)
  Collection<Territory> getTerritoriesWhereUnitsCantFight();

  class GetUnitsCantFightRequest implements GameMessage {
    public static final GameMessageType<GetUnitsCantFightRequest> TYPE =
        GameMessageType.of(
            "move.getUnitsCantFightRequest", SenderRule.ON_TURN, GetUnitsCantFightRequest.class);
  }

  @AllArgsConstructor
  class TerritoriesResponse implements GameMessage {
    public static final GameMessageType<TerritoriesResponse> TYPE =
        GameMessageType.of("move.territoriesResponse", SenderRule.REPLY, TerritoriesResponse.class);

    private final List<EntityRef> territories;

    static TerritoriesResponse of(final Collection<Territory> territories) {
      return new TerritoriesResponse(EntityRef.ofTerritories(territories));
    }

    public Collection<Territory> resolve(final GameData gameData) {
      return EntityRef.resolveTerritories(territories, gameData);
    }
  }

  @RemoteActionCode(17)
  @Override
  void setHasPostedTurnSummary(boolean hasPostedTurnSummary);

  @RemoteActionCode(20)
  @Override
  void recordTurnSummary(List<String> events);

  @RemoteActionCode(19)
  @Override
  @Nullable
  String undoMove(int moveIndex);

  @RemoteActionCode(5)
  @Override
  List<UndoableMove> getMovesMade();
}
