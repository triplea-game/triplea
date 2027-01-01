package games.strategy.triplea.delegate;

import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.history.IDelegateHistoryWriter;
import games.strategy.triplea.Constants;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import org.junit.jupiter.api.Test;

class EditDelegateTest extends AbstractClientSettingTestCase {
  @Test
  void refusesResourceThatTheGameDoesNotHave() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    gameData.getProperties().set(Constants.EDIT_MODE, true);
    final GamePlayer germans = GameDataTestUtil.germans(gameData);
    final IDelegateBridge bridge = newDelegateBridge(germans);
    when(bridge.getRemotePlayer().getGamePlayer()).thenReturn(germans);
    gameData
        .getHistory()
        .getHistoryWriter()
        .startNextStep("germanPurchase", "purchase", germans, "Purchase");
    final IDelegateHistoryWriter history = mock(IDelegateHistoryWriter.class);
    when(bridge.getHistoryWriter()).thenReturn(history);
    final EditDelegate delegate = new EditDelegate();
    delegate.initialize("edit", "Edit");
    delegate.setDelegateBridgeAndPlayer(bridge);

    assertThat(delegate.changeResource(germans, "Gold", 5)).isEqualTo("Unknown resource: Gold");

    verify(history, never()).startEvent(any(), any());
    verify(history, never()).addChildToEvent(any(), any());
  }
}
