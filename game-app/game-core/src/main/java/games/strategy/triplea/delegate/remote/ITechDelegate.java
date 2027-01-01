package games.strategy.triplea.delegate.remote;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.TechnologyFrontier;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.wire.WireNames;
import games.strategy.net.Messengers;
import games.strategy.triplea.delegate.data.TechResults;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.triplea.java.collections.IntegerMap;

/** Logic for spending tech tokens. */
public interface ITechDelegate extends IRemote {
  static void registerHandlers(final Messengers messengers, final GameData gameData) {
    messengers.registerMessageHandler(
        RollTechRequest.TYPE,
        (final RollTechRequest request, final ITechDelegate delegate) ->
            new RollTechResponse(
                delegate.rollTech(
                    request.rollCount,
                    request.getTechToRollFor(gameData),
                    request.newTokens,
                    request.getWhoPaysHowMuch(gameData))));
  }

  /**
   * Rolls for the specified tech.
   *
   * @param rollCount the number of tech rolls
   * @param techToRollFor the tech category to roll for, should be null if the game does not support
   *     rolling for certain techs
   * @param newTokens if WW2V3TechModel is used it set rollCount
   * @return TechResults. If the tech could not be rolled, then a message saying why.
   */
  @RemoteActionCode(8)
  TechResults rollTech(
      int rollCount,
      TechnologyFrontier techToRollFor,
      int newTokens,
      IntegerMap<GamePlayer> whoPaysHowMuch);

  class RollTechRequest implements GameMessage {
    public static final GameMessageType<RollTechRequest> TYPE =
        GameMessageType.of("tech.rollTechRequest", SenderRule.ON_TURN, RollTechRequest.class);

    private final int rollCount;
    @Nullable private final List<String> techsToRollFor;
    private final int newTokens;
    @Nullable private final Map<String, Integer> whoPaysHowMuch;

    public RollTechRequest(
        final int rollCount,
        final @Nullable TechnologyFrontier techToRollFor,
        final int newTokens,
        final @Nullable IntegerMap<GamePlayer> whoPaysHowMuch) {
      this.rollCount = rollCount;
      this.techsToRollFor = techToRollFor == null ? null : WireNames.of(techToRollFor.getTechs());
      this.newTokens = newTokens;
      this.whoPaysHowMuch = whoPaysHowMuch == null ? null : WireNames.of(whoPaysHowMuch);
    }

    /**
     * Returns a category without a name. A player who can choose a single tech rolls for a category
     * that the game does not have, and the delegate only looks at the techs in it.
     */
    private @Nullable TechnologyFrontier getTechToRollFor(final GameData gameData) {
      if (techsToRollFor == null) {
        return null;
      }
      final TechnologyFrontier category = new TechnologyFrontier("", gameData);
      category.addAdvance(
          WireNames.resolve(techsToRollFor, gameData.getTechnologyFrontier()::getAdvanceByName));
      return category;
    }

    private @Nullable IntegerMap<GamePlayer> getWhoPaysHowMuch(final GameData gameData) {
      return whoPaysHowMuch == null
          ? null
          : WireNames.resolve(whoPaysHowMuch, gameData.getPlayerList()::getPlayerId);
    }
  }

  @AllArgsConstructor
  class RollTechResponse implements GameMessage {
    public static final GameMessageType<RollTechResponse> TYPE =
        GameMessageType.of("tech.rollTechResponse", SenderRule.REPLY, RollTechResponse.class);

    @Getter private final TechResults techResults;
  }
}
