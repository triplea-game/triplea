package games.strategy.triplea;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.player.PlayerBridge;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.ui.TripleAFrame;
import javax.swing.ButtonModel;
import javax.swing.DefaultButtonModel;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.mockito.MockMakers;

class TripleAPlayerTest {
  @Test
  void editModeMenuItemFlipsBackWhenTheHostCannotSetEditMode() {
    final ButtonModel editModeMenuItem = new JToggleButton.ToggleButtonModel();
    final PlayerBridge playerBridge = mock(PlayerBridge.class);
    when(playerBridge.getRemotePersistentDelegate("edit"))
        .thenThrow(new IllegalStateException("No such delegate: edit"));
    final TripleAFrame frame =
        mock(TripleAFrame.class, withSettings().mockMaker(MockMakers.INLINE));
    when(frame.getEditModeButtonModel()).thenReturn(editModeMenuItem);
    // The menu item works while the player is in a step, here when choosing a political action.
    when(frame.getPoliticalActionChoice(any(), anyBoolean(), any()))
        .thenAnswer(
            invocation -> {
              SwingUtilities.invokeAndWait(() -> click(editModeMenuItem));
              await().until(() -> !editModeMenuItem.isSelected());
              return null;
            });
    final TripleAPlayer player = new TripleAPlayer("Germans", "Human", true);
    player.initialize(playerBridge, mock(GamePlayer.class));
    player.setFrame(frame);

    player.start("germansPolitics");

    assertThat(editModeMenuItem.isSelected()).isFalse();
  }

  private static void click(final ButtonModel button) {
    button.setArmed(true);
    button.setPressed(true);
    button.setPressed(false);
    assertThat(button.isSelected()).isTrue();
  }

  @Test
  void stepWhoseDelegateHasAnotherTypeIsReportedWithStepAndDelegate() {
    final IMoveDelegate moveDelegate = mock(IMoveDelegate.class);
    final PlayerBridge bridge = mock(PlayerBridge.class);
    when(bridge.getRemoteDelegate()).thenReturn(moveDelegate);
    when(bridge.getStepName()).thenReturn("russianBattle");
    // the default mock maker cannot mock a final class
    final TripleAFrame frame =
        mock(TripleAFrame.class, withSettings().mockMaker(MockMakers.INLINE));
    when(frame.getEditModeButtonModel()).thenReturn(new DefaultButtonModel());
    final TripleAPlayer player = new TripleAPlayer("Russians", "Human", false);
    player.initialize(bridge, null);
    player.setFrame(frame);

    assertThatThrownBy(() -> player.start("russianBattle"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage(
            "PlayerBridge step name: russianBattle, Remote class name: " + moveDelegate.getClass())
        .hasCauseInstanceOf(ClassCastException.class);
  }
}
