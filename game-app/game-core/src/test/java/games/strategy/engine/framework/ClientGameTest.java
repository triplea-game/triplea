package games.strategy.engine.framework;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.history.HistoryNode;
import games.strategy.net.INode;
import games.strategy.net.Messengers;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ClientGameTest extends AbstractClientSettingTestCase {
  @Test
  void followsTheHostToAStepWithoutAPlayer() {
    final Messengers messengers = mock(Messengers.class);
    when(messengers.getLocalNode()).thenReturn(mock(INode.class));
    final GameData gameData = TestMapGameData.MINIMAP.getGameData();
    final GamePlayer italians = gameData.getPlayerList().getPlayerId("Italians");
    new ClientGame(gameData, Set.of(), Map.of(), messengers);
    final var channel = ArgumentCaptor.forClass(IGameModifiedChannel.class);
    verify(messengers)
        .registerChannelSubscriber(channel.capture(), eq(IGame.GAME_MODIFICATION_CHANNEL));

    channel.getValue().stepChanged("gameInitDelegate", "initDelegate", null, 1, "", false);
    channel.getValue().stepChanged("italianEndTurn", "endTurn", italians, 1, "", false);
    channel.getValue().stepChanged("endRoundStep", "endRound", null, 1, "", false);

    assertThat(gameData.getSequence().getStep().getName()).isEqualTo("endRoundStep");
    assertThat(roundOfLastStep(gameData)).isEqualTo("Round: 1");

    channel.getValue().stepChanged("gameInitDelegate", "initDelegate", null, 2, "", false);

    assertThat(roundOfLastStep(gameData)).isEqualTo("Round: 2");
  }

  private static String roundOfLastStep(final GameData gameData) {
    return ((HistoryNode) gameData.getHistory().getLastNode().getParent()).getTitle();
  }
}
