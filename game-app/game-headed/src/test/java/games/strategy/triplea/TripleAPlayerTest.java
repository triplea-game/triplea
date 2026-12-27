package games.strategy.triplea;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.player.PlayerBridge;
import games.strategy.triplea.delegate.UndoableMove;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.ui.TripleAFrame;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.swing.ButtonModel;
import javax.swing.DefaultButtonModel;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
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

  @Nested
  class PerformAllOrNone {
    private final IMoveDelegate moveDelegate = mock(IMoveDelegate.class);
    private final List<UndoableMove> movesMade =
        new ArrayList<>(List.of(mock(UndoableMove.class), mock(UndoableMove.class)));
    private final MoveDescription load = mock(MoveDescription.class);
    private final MoveDescription sail = mock(MoveDescription.class);
    private final MoveDescription unload = mock(MoveDescription.class);

    @BeforeEach
    void hostMakesMoves() {
      when(moveDelegate.getMovesMade()).thenReturn(movesMade);
      when(moveDelegate.performMove(any()))
          .thenAnswer(
              invocation -> {
                movesMade.add(mock(UndoableMove.class));
                return Optional.empty();
              });
      when(moveDelegate.undoMove(anyInt()))
          .thenAnswer(
              invocation -> {
                movesMade.remove(invocation.<Integer>getArgument(0).intValue());
                return null;
              });
    }

    @Test
    void makesEveryMove() {
      assertThat(TripleAPlayer.performAllOrNone(List.of(load, sail, unload), moveDelegate))
          .isEmpty();

      assertThat(movesMade).hasSize(5);
    }

    @Test
    void refusedMoveUndoesTheOnesBeforeItAndNoOthers() {
      final List<UndoableMove> earlierMoves = List.copyOf(movesMade);
      doReturn(Optional.of("Can't unload")).when(moveDelegate).performMove(same(unload));

      assertThat(TripleAPlayer.performAllOrNone(List.of(load, sail, unload), moveDelegate))
          .contains("Can't unload");

      assertThat(movesMade).isEqualTo(earlierMoves);
    }

    @Test
    void tellsWhichMovesCouldNotBeUndone() {
      doReturn(Optional.of("Can't unload")).when(moveDelegate).performMove(same(unload));
      doReturn("Can't undo after AA fire").when(moveDelegate).undoMove(3);

      assertThat(TripleAPlayer.performAllOrNone(List.of(load, sail, unload), moveDelegate))
          .contains("Can't unload\nCan't undo after AA fire");
    }

    @Test
    void moveThatThePlayerCallsOffUndoesTheOnesBeforeItAndSkipsTheRest() {
      final List<UndoableMove> earlierMoves = List.copyOf(movesMade);
      doReturn(Optional.empty()).when(moveDelegate).performMove(same(sail));

      assertThat(TripleAPlayer.performAllOrNone(List.of(load, sail, unload), moveDelegate))
          .isEmpty();

      assertThat(movesMade).isEqualTo(earlierMoves);
      verify(moveDelegate, never()).performMove(same(unload));
    }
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
