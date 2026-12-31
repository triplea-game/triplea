package games.strategy.triplea.ui.panels.map;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButton;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.border.Border;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.basic.BasicPopupMenuUI;
import javax.swing.plaf.basic.BasicRadioButtonUI;
import javax.swing.plaf.basic.BasicTextFieldUI;

/** Makes a menu look like the cards on the map, whichever look and feel the player chose. */
final class MapMenuStyle {
  private static final Color BACKGROUND = new Color(MapCardStyle.BACKGROUND.getRGB());
  private static final Color BUTTON = new Color(45, 45, 54);
  private static final Color HIGHLIGHT = new Color(84, 84, 96);

  private MapMenuStyle() {}

  static void apply(final JPopupMenu menu) {
    // some looks paint a background of their own
    menu.setUI(new BasicPopupMenuUI());
    menu.setOpaque(true);
    menu.setBackground(BACKGROUND);
    menu.setBorder(BorderFactory.createLineBorder(MapCardStyle.LABEL));
    applyToChildren(menu);
  }

  private static void applyToChildren(final Container container) {
    for (final Component component : container.getComponents()) {
      if (component instanceof JComponent child) {
        applyTo(child);
        applyToChildren(child);
      }
    }
  }

  private static void applyTo(final JComponent component) {
    switch (component) {
      case JToggleButton choice -> {
        choice.setUI(new BasicRadioButtonUI());
        choice.setIcon(new ChoiceIcon());
        choice.setBorder(BorderFactory.createEmptyBorder(3, 4, 3, 8));
        highlightWhenUsed(choice, BACKGROUND);
      }
      case JButton button -> {
        button.setUI(new BasicButtonUI());
        button.setBorder(lineBorder(4, 10));
        highlightWhenUsed(button, BUTTON);
      }
      case JTextField field -> {
        field.setUI(new BasicTextFieldUI());
        field.setBorder(lineBorder(2, 5));
        field.setBackground(BUTTON);
        field.setCaretColor(MapCardStyle.TEXT);
        field.setSelectionColor(HIGHLIGHT);
        field.setSelectedTextColor(MapCardStyle.TEXT);
      }
      default -> component.setOpaque(false);
    }
    component.setForeground(MapCardStyle.TEXT);
  }

  private static Border lineBorder(final int vertical, final int horizontal) {
    return BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(MapCardStyle.LABEL),
        BorderFactory.createEmptyBorder(vertical, horizontal, vertical, horizontal));
  }

  /** Under the mouse, or where the keyboard is. */
  private static void highlightWhenUsed(final AbstractButton button, final Color usual) {
    button.setOpaque(true);
    button.setRolloverEnabled(true);
    final Runnable update =
        () ->
            button.setBackground(
                button.getModel().isRollover() || button.isFocusOwner() ? HIGHLIGHT : usual);
    update.run();
    button.getModel().addChangeListener(e -> update.run());
    button.addFocusListener(
        new FocusListener() {
          @Override
          public void focusGained(final FocusEvent e) {
            update.run();
          }

          @Override
          public void focusLost(final FocusEvent e) {
            update.run();
          }
        });
  }

  private static final class ChoiceIcon implements Icon {
    private static final int SIZE = 14;

    @Override
    public void paintIcon(final Component c, final Graphics graphics, final int x, final int y) {
      final AbstractButton button = (AbstractButton) c;
      final Graphics2D g = (Graphics2D) graphics.create();
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      final int arc = button instanceof JRadioButton ? SIZE : 4;
      g.setColor(BUTTON);
      g.fillRoundRect(x, y, SIZE - 1, SIZE - 1, arc, arc);
      g.setColor(MapCardStyle.LABEL);
      g.drawRoundRect(x, y, SIZE - 1, SIZE - 1, arc, arc);
      if (button.isSelected()) {
        g.setColor(MapCardStyle.TEXT);
        if (button instanceof JRadioButton) {
          g.fillOval(x + 4, y + 4, SIZE - 8, SIZE - 8);
        } else {
          g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
          g.drawPolyline(new int[] {x + 3, x + 6, x + 10}, new int[] {y + 7, y + 10, y + 4}, 3);
        }
      }
      g.dispose();
    }

    @Override
    public int getIconWidth() {
      return SIZE;
    }

    @Override
    public int getIconHeight() {
      return SIZE;
    }
  }
}
