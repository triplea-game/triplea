package games.strategy.triplea;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.player.PlayerBridge;
import games.strategy.triplea.delegate.battle.IBattle;
import games.strategy.triplea.delegate.data.BattleListing;
import games.strategy.triplea.delegate.data.FightBattleDetails;
import games.strategy.triplea.delegate.remote.IBattleDelegate;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.ui.TripleAFrame;
import games.strategy.triplea.ui.UiContext;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.ButtonModel;
import javax.swing.DefaultButtonModel;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.MockMakers;
import org.triplea.sound.ClipPlayer;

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

  @ParameterizedTest
  @CsvSource({"0,false,0", "0,true,1", "2,false,1", "3,true,1"})
  void theBattlePhaseWaitsForThePlayerOnlyAfterItsLastBattle(
      final int battles, final boolean foughtAsThePhaseBegan, final int waits) {
    final BattleListing noBattles = new BattleListing(Set.of(), battle -> List.of());
    final AtomicInteger left = new AtomicInteger(battles);
    final IBattleDelegate delegate = mock(IBattleDelegate.class);
    when(delegate.getBattleListing())
        .thenAnswer(invocation -> left.get() == 0 ? noBattles : mock(BattleListing.class));
    when(delegate.fightBattle(any(), anyBoolean(), any()))
        .thenAnswer(
            invocation -> {
              left.decrementAndGet();
              return null;
            });
    final PlayerBridge bridge = mock(PlayerBridge.class);
    when(bridge.getRemoteDelegate()).thenReturn(delegate);
    final TripleAFrame frame =
        mock(TripleAFrame.class, withSettings().mockMaker(MockMakers.INLINE));
    when(frame.getEditModeButtonModel()).thenReturn(new DefaultButtonModel());
    final UiContext uiContext = mock(UiContext.class);
    when(uiContext.getClipPlayer()).thenReturn(mock(ClipPlayer.class));
    when(frame.getUiContext()).thenReturn(uiContext);
    when(frame.isBattleOnCardOf(any())).thenReturn(foughtAsThePhaseBegan);
    when(frame.getBattleOffEdt(any(), any()))
        .thenReturn(
            FightBattleDetails.builder()
                .where(mock(Territory.class))
                .battleType(IBattle.BattleType.NORMAL)
                .build());
    final GamePlayer germans = mock(GamePlayer.class);
    final TripleAPlayer player = new TripleAPlayer("Germans", "Human", true);
    player.initialize(bridge, germans);
    player.setFrame(frame);

    player.start("germansBattle");

    verify(frame, times(waits)).waitForEndOfBattlesOffEdt(germans, noBattles);
    assertThat(left).hasValue(0);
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
