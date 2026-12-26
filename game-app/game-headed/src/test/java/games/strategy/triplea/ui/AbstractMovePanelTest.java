package games.strategy.triplea.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.triplea.delegate.UndoableMove;
import games.strategy.triplea.delegate.remote.IAbstractMoveDelegate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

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
}
