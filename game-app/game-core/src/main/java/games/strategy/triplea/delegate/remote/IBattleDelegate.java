package games.strategy.triplea.delegate.remote;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.wire.EntityRef;
import games.strategy.engine.message.wire.ErrorResponse;
import games.strategy.net.Messengers;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.delegate.data.BattleListing;
import java.util.Collection;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.triplea.java.RemoveOnNextMajorRelease;

/** Logic for querying and fighting pending battles. */
public interface IBattleDelegate extends IRemote {
  static void registerHandlers(final Messengers messengers, final GameData gameData) {
    messengers.registerMessageHandler(
        GetBattleListingRequest.TYPE,
        (final GetBattleListingRequest request, final IBattleDelegate delegate) ->
            new GetBattleListingResponse(delegate.getBattleListing()));
    messengers.registerMessageHandler(
        FightBattleRequest.TYPE,
        (final FightBattleRequest request, final IBattleDelegate delegate) ->
            new ErrorResponse(
                delegate.fightBattle(
                    request.where.resolveTerritory(gameData),
                    request.getType().isBombingRun(),
                    request.getType())));
  }

  /** Returns the battles currently waiting to be fought. */
  @RemoteActionCode(3)
  BattleListing getBattleListing();

  class GetBattleListingRequest implements GameMessage {
    public static final GameMessageType<GetBattleListingRequest> TYPE =
        GameMessageType.of(
            "battle.getBattleListingRequest", SenderRule.ON_TURN, GetBattleListingRequest.class);
  }

  class GetBattleListingResponse implements GameMessage {
    public static final GameMessageType<GetBattleListingResponse> TYPE =
        GameMessageType.of(
            "battle.getBattleListingResponse", SenderRule.REPLY, GetBattleListingResponse.class);

    private final Map<String, List<EntityRef>> battles;

    GetBattleListingResponse(final BattleListing battleListing) {
      this.battles = new LinkedHashMap<>();
      battleListing
          .getBattlesMap()
          .forEach(
              (type, territories) ->
                  battles.put(type.name(), EntityRef.ofTerritories(territories)));
    }

    public BattleListing getBattleListing(final GameData gameData) {
      final Map<BattleType, Collection<Territory>> territoriesByType =
          new EnumMap<>(BattleType.class);
      battles.forEach(
          (type, territories) ->
              territoriesByType.put(
                  BattleType.valueOf(type), EntityRef.resolveTerritories(territories, gameData)));
      return new BattleListing(territoriesByType);
    }
  }

  class FightBattleRequest implements GameMessage {
    public static final GameMessageType<FightBattleRequest> TYPE =
        GameMessageType.of(
            "battle.fightBattleRequest", SenderRule.ON_TURN, FightBattleRequest.class);

    private final EntityRef where;
    private final String type;

    public FightBattleRequest(final Territory where, final BattleType type) {
      this.where = EntityRef.of(where);
      this.type = type.name();
    }

    private BattleType getType() {
      return BattleType.valueOf(type);
    }
  }

  /**
   * Fight the battle in the given country.
   *
   * @param where - where to fight
   * @param bombing - fight a bombing raid
   * @return an error string if the battle could not be fought or an error occurred, null otherwise
   */
  @RemoteActionCode(2)
  @RemoveOnNextMajorRelease("Remove 'boolean bombing' parameter")
  String fightBattle(Territory where, boolean bombing, BattleType type);
}
