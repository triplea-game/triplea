package games.strategy.triplea.ui.panels.map;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** The look shared by the cards drawn beside territories. */
final class MapCardStyle {
  static final Font HEADLINE_FONT = new Font(Font.DIALOG, Font.BOLD, 13);
  static final Font LABEL_FONT = new Font(Font.DIALOG, Font.PLAIN, 10);
  static final Font COUNT_FONT = new Font(Font.DIALOG, Font.BOLD, 11);
  static final Color BACKGROUND = new Color(22, 22, 26, 225);
  static final Color TEXT = new Color(240, 240, 240);
  static final Color LABEL = new Color(175, 175, 175);
  static final Color STALE_TEXT = new Color(150, 150, 150);
  static final Color GOOD = new Color(110, 215, 110);
  static final Color RISKY = new Color(245, 195, 70);
  static final Color BAD = new Color(245, 105, 95);
  static final Color DIVIDER = new Color(255, 255, 255, 51);
  static final int PADDING = 6;
  static final int GAP_FROM_CENTER = 22;
  static final int LABEL_GAP = 8;
  static final String SEPARATOR = " · ";
  private static final int ARROW_SIZE = 9;
  static final int VIEW_MARGIN = 4;

  private MapCardStyle() {}

  static void setRenderingHints(final Graphics2D g) {
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(
        RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    g.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
  }

  static void drawBox(final Graphics2D g, final Rectangle bounds, final Color border) {
    final var shape =
        new RoundRectangle2D.Double(bounds.x, bounds.y, bounds.width, bounds.height, 10, 10);
    g.setColor(BACKGROUND);
    g.fill(shape);
    g.setStroke(new BasicStroke(2f));
    g.setColor(border);
    g.draw(shape);
  }

  /**
   * Slides a card back inside the view when its territory is on screen; cards of off-screen
   * territories stay off screen with them.
   */
  static int keepInView(
      final int start, final int size, final int viewSize, final double territoryCenter) {
    if (territoryCenter < 0 || territoryCenter > viewSize) {
      return start;
    }
    return Math.clamp(start, VIEW_MARGIN, Math.max(VIEW_MARGIN, viewSize - size - VIEW_MARGIN));
  }

  /**
   * What an arrow from the card points at: the unit in the middle of the territory. It must not
   * depend on where the card is, or the arrow would jump while the player drags the card.
   */
  static Point2D arrowTarget(final List<Rectangle> units, final Point middleOfTerritory) {
    return units.stream()
        .<Point2D>map(unit -> new Point2D.Double(unit.getCenterX(), unit.getCenterY()))
        .min(Comparator.comparingDouble(middleOfTerritory::distance))
        .orElse(middleOfTerritory);
  }

  static double distance(final Rectangle card, final Rectangle2D unit) {
    return Math.hypot(
        Math.max(0, Math.max(unit.getMinX() - card.getMaxX(), card.getMinX() - unit.getMaxX())),
        Math.max(0, Math.max(unit.getMinY() - card.getMaxY(), card.getMinY() - unit.getMaxY())));
  }

  /** Points from a moved card back to the territory it belongs to. */
  static void drawLeader(final Graphics2D g, final Point2D center, final Rectangle cardBounds) {
    final double fromX = Math.clamp(center.getX(), cardBounds.getMinX(), cardBounds.getMaxX());
    final double fromY = Math.clamp(center.getY(), cardBounds.getMinY(), cardBounds.getMaxY());
    final double length = Math.hypot(center.getX() - fromX, center.getY() - fromY);
    if (length < ARROW_SIZE) {
      return;
    }
    final double ux = (center.getX() - fromX) / length;
    final double uy = (center.getY() - fromY) / length;
    final Path2D arrowHead = new Path2D.Double();
    arrowHead.moveTo(center.getX(), center.getY());
    arrowHead.lineTo(
        center.getX() - ARROW_SIZE * ux + ARROW_SIZE * 0.5 * uy,
        center.getY() - ARROW_SIZE * uy - ARROW_SIZE * 0.5 * ux);
    arrowHead.lineTo(
        center.getX() - ARROW_SIZE * ux - ARROW_SIZE * 0.5 * uy,
        center.getY() - ARROW_SIZE * uy + ARROW_SIZE * 0.5 * ux);
    arrowHead.closePath();
    final var line =
        new Line2D.Double(
            fromX, fromY, center.getX() - ARROW_SIZE * ux, center.getY() - ARROW_SIZE * uy);
    // dark outline first so the leader shows on light and dark map colors
    g.setColor(BACKGROUND);
    g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.draw(line);
    g.draw(arrowHead);
    g.setColor(TEXT);
    g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.draw(line);
    g.fill(arrowHead);
  }

  static String formatTuv(final double swing) {
    return String.format(Locale.ROOT, "%s %+.0f", swing >= 0 ? "▲" : "▼", swing);
  }
}
