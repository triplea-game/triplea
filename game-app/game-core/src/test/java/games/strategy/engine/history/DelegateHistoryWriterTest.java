package games.strategy.engine.history;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import games.strategy.engine.data.GameData;
import games.strategy.engine.framework.IGame;
import games.strategy.engine.framework.IGameModifiedChannel;
import games.strategy.net.LocalNoOpMessenger;
import games.strategy.net.Messengers;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import org.junit.jupiter.api.Test;

class DelegateHistoryWriterTest {
  @Test
  void historyOnTheSameNodeGetsTheDetailsOfEvents() {
    final GameData gameData = TestMapGameData.MINIMAP.getGameData();
    final var units = List.copyOf(gameData.getUnits().getUnits());
    final DiceRoll dice = new DiceRoll(new int[] {0, 5}, 1, 2, false, "Italians");
    final IGameModifiedChannel channel = mock(IGameModifiedChannel.class);
    final Messengers messengers = new Messengers(new LocalNoOpMessenger());
    messengers.registerChannelSubscriber(channel, IGame.GAME_MODIFICATION_CHANNEL);
    final var historyWriter = new DelegateHistoryWriter(messengers, gameData);

    historyWriter.startEvent("Battle in Rome", units);
    historyWriter.addChildToEvent("Italians roll", dice);

    verify(channel).startHistoryEvent("Battle in Rome", units);
    verify(channel).addChildToEvent("Italians roll", dice);
  }
}
