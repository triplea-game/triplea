package games.strategy.ui;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Component;
import java.awt.Container;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import org.junit.jupiter.api.Test;

/**
 * Lives in game-headed because the arrow button images are assets that only this module has on its
 * classpath.
 */
final class ScrollableTextFieldTest {
  @Test
  void minimumSizeIsPreferredSize() {
    final ScrollableTextField textField = new ScrollableTextField(0, 5);

    assertThat(textField.getMinimumSize()).isEqualTo(textField.getPreferredSize());
  }

  @Test
  void arrowButtonsStayOnTheTextFieldRowWhenTheCellIsTooNarrow() {
    final ScrollableTextField textField = new ScrollableTextField(0, 5);
    // like a purchase window cell: a label above the field that makes the cell want more width
    final JPanel cell = new JPanel(new GridBagLayout());
    final GridBagConstraints constraints = new GridBagConstraints();
    constraints.gridy = 0;
    cell.add(new JLabel("a label wider than the text field and its buttons"), constraints);
    constraints.gridy = 1;
    cell.add(textField, constraints);

    cell.setSize(cell.getPreferredSize().width - 1, cell.getPreferredSize().height);
    layOut(cell);

    final Component arrowButtons = textField.getComponent(1);
    assertThat(arrowButtons.getY()).isZero();
    assertThat(arrowButtons.getX() + arrowButtons.getWidth())
        .isLessThanOrEqualTo(textField.getWidth());
  }

  private static void layOut(final Container container) {
    container.doLayout();
    for (final Component child : container.getComponents()) {
      if (child instanceof Container childContainer) {
        layOut(childContainer);
      }
    }
  }
}
