package games.strategy.engine.random;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.framework.IGame;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.wire.WireNames;
import games.strategy.net.Messengers;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import javax.annotation.Nullable;
import org.triplea.java.collections.IntegerMap;

/** A service that generates dice statistics for each player in the game. */
public interface IRandomStats extends IRemote {
  RemoteName RANDOM_STATS_REMOTE_NAME =
      new RemoteName(
          "games.strategy.engine.random.RandomStats.RANDOM_STATS_REMOTE_NAME", IRandomStats.class);

  /**
   * Identifies the purpose for which dice are rolled. Used to group dice statistics into various
   * buckets.
   */
  enum DiceType {
    COMBAT,
    BOMBING,
    NONCOMBAT,
    TECH,
    ENGINE
  }

  static void registerHandlers(final Messengers messengers, final GameData gameData) {
    messengers.registerMessageHandler(
        GetRandomStatsRequest.TYPE,
        (final GetRandomStatsRequest request, final IRandomStats stats) ->
            new GetRandomStatsResponse(stats.getRandomStats(gameData.getDiceSides())));
  }

  /** Asks the host for the statistics of a game that runs. */
  static RandomStatsDetails ofGame(final IGame game) {
    return game.getMessengers()
        .invokeRemoteMessage(
            RANDOM_STATS_REMOTE_NAME, new GetRandomStatsRequest(), GetRandomStatsResponse.TYPE)
        .getRandomStats(game.getData());
  }

  @RemoteActionCode(0)
  RandomStatsDetails getRandomStats(int diceSides);

  /** Typed request for the current dice statistics. */
  class GetRandomStatsRequest implements GameMessage {
    public static final GameMessageType<GetRandomStatsRequest> TYPE =
        GameMessageType.of(
            "randomStats.getRandomStatsRequest", SenderRule.ANYONE, GetRandomStatsRequest.class);
  }

  /** Typed reply with how often each number was rolled. The receiver works out the statistics. */
  class GetRandomStatsResponse implements GameMessage {
    public static final GameMessageType<GetRandomStatsResponse> TYPE =
        GameMessageType.of(
            "randomStats.getRandomStatsResponse", SenderRule.REPLY, GetRandomStatsResponse.class);

    private final Map<String, Map<Integer, Integer>> rollsByPlayer = new LinkedHashMap<>();

    /** The rolls that were not made in combat, or null if there were none. */
    @Nullable private final Map<Integer, Integer> otherRolls;

    GetRandomStatsResponse(final RandomStatsDetails randomStats) {
      final Map<GamePlayer, IntegerMap<Integer>> rolls = randomStats.getData();
      rolls.forEach(
          (player, playersRolls) -> {
            if (player != null) {
              rollsByPlayer.put(player.getName(), toMap(playersRolls));
            }
          });
      this.otherRolls = rolls.containsKey(null) ? toMap(rolls.get(null)) : null;
    }

    private static Map<Integer, Integer> toMap(final IntegerMap<Integer> rolls) {
      final Map<Integer, Integer> result = new TreeMap<>();
      rolls.entrySet().forEach(entry -> result.put(entry.getKey(), entry.getValue()));
      return result;
    }

    public RandomStatsDetails getRandomStats(final GameData gameData) {
      final Map<GamePlayer, IntegerMap<Integer>> rolls = new HashMap<>();
      rollsByPlayer.forEach(
          (name, playersRolls) ->
              rolls.put(
                  WireNames.resolve(name, gameData.getPlayerList()::getPlayerId),
                  new IntegerMap<>(playersRolls)));
      if (otherRolls != null) {
        rolls.put(null, new IntegerMap<>(otherRolls));
      }
      return new RandomStatsDetails(rolls, gameData.getDiceSides());
    }
  }
}
