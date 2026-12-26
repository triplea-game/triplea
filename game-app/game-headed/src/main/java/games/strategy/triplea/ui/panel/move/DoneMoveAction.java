package games.strategy.triplea.ui.panel.move;

import games.strategy.engine.framework.I18n;
import games.strategy.triplea.ui.AbstractUndoableMovesPanel;
import java.awt.Component;
import java.util.function.Function;
import javax.annotation.Nonnull;
import javax.swing.JComponent;
import javax.swing.JOptionPane;
import lombok.AllArgsConstructor;
import lombok.Builder;

@Builder
@AllArgsConstructor
class DoneMoveAction {

  @Nonnull private final JComponent parentComponent;
  @Nonnull private final AbstractUndoableMovesPanel undoableMovesPanel;
  @Nonnull private final Component unitScrollerPanel;

  @Builder.Default
  private Function<JComponent, Boolean> confirmNoMovement =
      parentComponent ->
          JOptionPane.showConfirmDialog(
                  JOptionPane.getFrameForComponent(parentComponent),
                  I18n.text("actions.DoneMoveAction.confirm"),
                  I18n.text("actions.DoneMoveAction.title"),
                  JOptionPane.YES_NO_OPTION)
              == JOptionPane.YES_OPTION;

  boolean doneMoveAction() {
    final boolean done = undoableMovesPanel.movesMade() || confirmNoMovement.apply(parentComponent);
    if (done) {
      unitScrollerPanel.setVisible(false);
    }
    return done;
  }
}
