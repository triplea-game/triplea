package games.strategy.triplea.delegate.remote;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.TechnologyFrontier;
import games.strategy.engine.message.RemoteName;
import games.strategy.net.Messengers;
import games.strategy.triplea.delegate.data.TechResults;
import org.triplea.java.collections.IntegerMap;

/** Sends the calls of a player to the technology delegate as messages. */
class TechDelegateMessages extends DelegateMessages implements ITechDelegate {
  TechDelegateMessages(
      final RemoteName delegate, final Messengers messengers, final GameData gameData) {
    super(delegate, messengers, gameData);
  }

  @Override
  public TechResults rollTech(
      final int rollCount,
      final TechnologyFrontier techToRollFor,
      final int newTokens,
      final IntegerMap<GamePlayer> whoPaysHowMuch) {
    return ask(
            new RollTechRequest(rollCount, techToRollFor, newTokens, whoPaysHowMuch),
            RollTechResponse.TYPE)
        .getTechResults();
  }
}
