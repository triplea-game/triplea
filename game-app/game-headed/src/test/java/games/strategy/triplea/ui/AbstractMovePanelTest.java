package games.strategy.triplea.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.player.PlayerBridge;
import games.strategy.triplea.delegate.UndoableMove;
import games.strategy.triplea.delegate.remote.IAbstractMoveDelegate;
import games.strategy.triplea.ui.panels.map.MapPanel;
import java.awt.Component;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.MockMakers;

class AbstractMovePanelTest {
  @SuppressWarnings("unchecked")
  private final IAbstractMoveDelegate<UndoableMove> moveDelegate =
      mock(IAbstractMoveDelegate.class);

  @Test
  void undoesTheLatestMoveFirstAndCarriesOnPastErrors() {
    when(moveDelegate.undoMove(2)).thenReturn("can't undo 2");

    final List<String> errors =
        AbstractMovePanel.undoInReverseOrder(moveDelegate, List.of(0, 2, 1));

    assertThat(errors).containsExactly("can't undo 2");
    final InOrder inOrder = inOrder(moveDelegate);
    inOrder.verify(moveDelegate).undoMove(2);
    inOrder.verify(moveDelegate).undoMove(1);
    inOrder.verify(moveDelegate).undoMove(0);
  }

  /** The host lists the moves that can be undone only until the step ends. */
  @Test
  void stepGoesOnUntilTheHostHasListedTheMoves() throws Exception {
    final CountDownLatch hostAnswers = new CountDownLatch(1);
    final PlayerBridge playerBridge = mock(PlayerBridge.class);
    when(playerBridge.getRemoteDelegate()).thenReturn(moveDelegate);
    when(moveDelegate.getMovesMade())
        .thenAnswer(
            invocation -> {
              hostAnswers.await();
              return List.of();
            });
    final TestMovePanel panel = new TestMovePanel(newFrame());

    final CompletableFuture<List<MoveDescription>> step =
        CompletableFuture.supplyAsync(() -> panel.waitForMove(playerBridge));
    await().until(panel::hasSetUp);
    await()
        .during(Duration.ofMillis(300))
        .untilAsserted(
            () -> {
              SwingUtilities.invokeAndWait(panel::performDone);
              assertThat(step).isNotDone();
            });
    hostAnswers.countDown();

    assertThat(step.get(10, TimeUnit.SECONDS)).isEmpty();
  }

  @Test
  void stepEndsAlthoughTheHostHasNotListedTheMoves() throws Exception {
    final PlayerBridge playerBridge = mock(PlayerBridge.class);
    when(playerBridge.getRemoteDelegate()).thenReturn(moveDelegate);
    when(moveDelegate.getMovesMade()).thenThrow(new IllegalStateException("The host refused"));
    final TestMovePanel panel = new TestMovePanel(newFrame());

    final CompletableFuture<List<MoveDescription>> step =
        CompletableFuture.supplyAsync(() -> panel.waitForMove(playerBridge));
    await().until(panel::hasSetUp);
    await()
        .untilAsserted(
            () -> {
              SwingUtilities.invokeAndWait(panel::performDone);
              assertThat(step).isDone();
            });

    assertThat(step).isCompletedWithValue(List.of());
  }

  private static TripleAFrame newFrame() {
    final TripleAFrame frame =
        mock(TripleAFrame.class, withSettings().mockMaker(MockMakers.INLINE));
    final MapPanel mapPanel = mock(MapPanel.class, withSettings().mockMaker(MockMakers.INLINE));
    when(frame.getMapPanel()).thenReturn(mapPanel);
    when(mapPanel.getUiContext()).thenReturn(mock(UiContext.class));
    return frame;
  }

  private static class TestMovePanel extends AbstractMovePanel {
    private static final long serialVersionUID = 1L;

    private volatile boolean hasSetUp = false;

    TestMovePanel(final TripleAFrame frame) {
      super(frame);
      undoableMovesPanel =
          mock(AbstractUndoableMovesPanel.class, withSettings().mockMaker(MockMakers.INLINE));
    }

    boolean hasSetUp() {
      return hasSetUp;
    }

    @Override
    protected void setUpSpecific() {
      hasSetUp = true;
    }

    @Override
    protected boolean doneMoveAction() {
      return true;
    }

    @Override
    protected Component getUnitScrollerPanel() {
      return new JPanel();
    }

    @Override
    protected boolean setCancelButton() {
      return false;
    }

    @Override
    protected void cancelMoveAction() {}

    @Override
    protected void undoMoveSpecific() {}

    @Override
    protected void cleanUpSpecific() {}
  }
}
