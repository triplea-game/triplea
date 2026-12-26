package games.strategy.triplea.settings;

import com.formdev.flatlaf.util.UIScale;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import javax.swing.AbstractButton;
import javax.swing.Icon;

/**
 * Makes a check box look like an on/off switch, which says that a click takes effect at once. Draws
 * itself, so that it looks the same with every look-and-feel.
 */
final class SwitchIcon implements Icon {
  private static final int WIDTH = 38;
  private static final int HEIGHT = 22;
  private static final int MARGIN = 3;

  /** Space around the switch for the ring that shows the keyboard focus. */
  private static final int FOCUS_GAP = 2;

  @Override
  public int getIconWidth() {
    return UIScale.scale(WIDTH + 2 * FOCUS_GAP);
  }

  @Override
  public int getIconHeight() {
    return UIScale.scale(HEIGHT + 2 * FOCUS_GAP);
  }

  @Override
  public void paintIcon(final Component c, final Graphics graphics, final int x, final int y) {
    final boolean on = c instanceof AbstractButton button && button.isSelected();
    final Graphics2D g = (Graphics2D) graphics.create();
    try {
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.translate(x, y);
      UIScale.scaleGraphics(g);
      final Color track = on ? SettingsStyle.ACCENT : SettingsStyle.mutedForeground();
      if (c.hasFocus()) {
        g.setColor(SettingsStyle.ACCENT);
        g.draw(
            new RoundRectangle2D.Double(
                0.5,
                0.5,
                WIDTH + 2 * FOCUS_GAP - 1,
                HEIGHT + 2 * FOCUS_GAP - 1,
                HEIGHT + 2 * FOCUS_GAP,
                HEIGHT + 2 * FOCUS_GAP));
      }
      g.setColor(track);
      g.fill(new RoundRectangle2D.Double(FOCUS_GAP, FOCUS_GAP, WIDTH, HEIGHT, HEIGHT, HEIGHT));
      final int knob = HEIGHT - 2 * MARGIN;
      g.setColor(Color.WHITE);
      g.fill(
          new Ellipse2D.Double(
              FOCUS_GAP + (on ? WIDTH - MARGIN - knob : MARGIN), FOCUS_GAP + MARGIN, knob, knob));
    } finally {
      g.dispose();
    }
  }
}
