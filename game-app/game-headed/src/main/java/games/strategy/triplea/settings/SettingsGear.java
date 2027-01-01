package games.strategy.triplea.settings;

import com.formdev.flatlaf.util.UIScale;
import games.strategy.engine.framework.I18n;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.SwingUtilities;
import lombok.experimental.UtilityClass;

/** The gear button that opens the settings of the window or panel it sits in. */
@UtilityClass
public class SettingsGear {
  /** The button never takes the focus, because space and enter drive the windows it sits in. */
  public static JButton newButton(final SettingsPage page) {
    final JButton button = new JButton(new GearIcon());
    final String name = I18n.text("settings.SettingsGear.name", page.getTitle());
    button.setToolTipText(name);
    button.getAccessibleContext().setAccessibleName(name);
    button.setFocusable(false);
    button.setMargin(new Insets(2, 4, 2, 4));
    // only some look-and-feels know this; the others show a normal button
    button.putClientProperty("JButton.buttonType", "toolBarButton");
    button.addActionListener(
        e -> SettingsWindow.INSTANCE.open(SwingUtilities.getWindowAncestor(button), page));
    return button;
  }

  /** Draws itself, so that it takes the text color of the theme and scales with the UI. */
  private static final class GearIcon implements Icon {
    private static final int SIZE = 16;
    private static final int TEETH = 8;

    @Override
    public int getIconWidth() {
      return UIScale.scale(SIZE);
    }

    @Override
    public int getIconHeight() {
      return UIScale.scale(SIZE);
    }

    @Override
    public void paintIcon(final Component c, final Graphics graphics, final int x, final int y) {
      final Graphics2D g = (Graphics2D) graphics.create();
      try {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.translate(x, y);
        UIScale.scaleGraphics(g);
        g.setColor(c.getForeground());
        g.fill(newShape());
      } finally {
        g.dispose();
      }
    }

    private static Area newShape() {
      final double center = SIZE / 2.0;
      final Area gear = circle(center, center * 0.72);
      for (int i = 0; i < TEETH; i++) {
        final Area tooth =
            new Area(
                new RoundRectangle2D.Double(center * 0.8, 0, center * 0.4, center * 0.5, 1, 1));
        tooth.transform(AffineTransform.getRotateInstance(2 * Math.PI * i / TEETH, center, center));
        gear.add(tooth);
      }
      gear.subtract(circle(center, center * 0.32));
      return gear;
    }

    private static Area circle(final double center, final double radius) {
      return new Area(
          new Ellipse2D.Double(center - radius, center - radius, 2 * radius, 2 * radius));
    }
  }
}
