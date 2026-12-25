package games.strategy.triplea.settings;

import java.awt.Color;
import java.awt.Font;
import java.util.function.Consumer;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.UIManager;
import lombok.experimental.UtilityClass;

/** Fonts and colors of the settings window, all derived from the current look-and-feel. */
@UtilityClass
class SettingsStyle {
  static final Color ACCENT = new Color(0x3D8BFD);

  static Color mutedForeground() {
    return mix(0.62);
  }

  static Color separator() {
    return mix(0.14);
  }

  static Color sidebarBackground() {
    return mix(0.05);
  }

  /** The look-and-feel's text color on top of its background, {@code share} from 0 to 1. */
  private static Color mix(final double share) {
    final Color foreground = UIManager.getColor("Label.foreground");
    final Color background = UIManager.getColor("Panel.background");
    return new Color(
        mix(foreground.getRed(), background.getRed(), share),
        mix(foreground.getGreen(), background.getGreen(), share),
        mix(foreground.getBlue(), background.getBlue(), share));
  }

  private static int mix(final int foreground, final int background, final double share) {
    return (int) Math.round(foreground * share + background * (1 - share));
  }

  static Font font(final int style, final float sizeFactor) {
    final Font base = UIManager.getFont("Label.font");
    return base.deriveFont(style, base.getSize2D() * sizeFactor);
  }

  /** A label whose style is applied again when the player switches the theme or the UI scale. */
  static JLabel label(final String text, final Consumer<JComponent> style) {
    return new JLabel(text) {
      private static final long serialVersionUID = 1L;

      @Override
      public void updateUI() {
        super.updateUI();
        style.accept(this);
      }
    };
  }
}
