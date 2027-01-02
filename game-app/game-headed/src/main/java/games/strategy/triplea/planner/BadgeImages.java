package games.strategy.triplea.planner;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.List;
import lombok.experimental.UtilityClass;

@UtilityClass
class BadgeImages {
  private static final int EDGE = 2;
  static final Point ANCHOR = new Point(Badge.SIZE / 2 + EDGE, Badge.SIZE / 2 + EDGE);

  /** Draws the texts next to each other in one rounded box. */
  static BufferedImage draw(final List<String> buttons, final Color color) {
    final int width = buttons.size() * Badge.SIZE;
    final BufferedImage image =
        new BufferedImage(width + 2 * EDGE, Badge.SIZE + 2 * EDGE, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D graphics = image.createGraphics();
    graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    graphics.setColor(color);
    graphics.fillRoundRect(EDGE, EDGE, width, Badge.SIZE, Badge.SIZE, Badge.SIZE);
    graphics.setColor(Color.white);
    graphics.setStroke(new BasicStroke(EDGE));
    graphics.drawRoundRect(EDGE, EDGE, width - 1, Badge.SIZE - 1, Badge.SIZE, Badge.SIZE);
    graphics.setFont(new Font(Font.DIALOG, Font.BOLD, 14));
    final FontMetrics metrics = graphics.getFontMetrics();
    for (int i = 0; i < buttons.size(); i++) {
      final String text = buttons.get(i);
      graphics.drawString(
          text,
          EDGE + i * Badge.SIZE + (Badge.SIZE - metrics.stringWidth(text)) / 2,
          EDGE + (Badge.SIZE - metrics.getHeight()) / 2 + metrics.getAscent());
    }
    graphics.dispose();
    return image;
  }
}
