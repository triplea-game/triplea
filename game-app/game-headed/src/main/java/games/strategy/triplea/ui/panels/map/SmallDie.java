package games.strategy.triplea.ui.panels.map;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.List;

/** A die drawn as shapes, as the pictures of the map's dice are fuzzy at this size. */
final class SmallDie {
  private static final Color FACE = new Color(253, 250, 240);
  private static final Color FACE_EDGE = new Color(170, 160, 140);
  private static final Color PIP = new Color(20, 18, 16);
  // as the dice of most maps with more than six sides
  private static final Color NUMBERED_DIE = new Color(52, 52, 220);
  private static final Color NUMBER = Color.WHITE;
  private static final double WIDEST_NUMBER = 0.75;

  private SmallDie() {}

  static void draw(
      final Graphics2D graphics,
      final int number,
      final int diceSides,
      final int left,
      final int top,
      final int size) {
    final Graphics2D g = (Graphics2D) graphics.create();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    // otherwise the pips end up at uneven distances
    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    g.translate(left, top);
    if (diceSides <= 6) {
      drawFace(g, size);
      if (number <= 6) {
        drawPips(g, number, size);
      } else {
        drawNumber(g, number, size, PIP);
      }
    } else {
      // two digits need all of the die, so it has no edges between its sides
      g.setColor(NUMBERED_DIE);
      g.fill(polygon(10, size / 2.0, size / 2.0));
      drawNumber(g, number, size, NUMBER);
    }
    g.dispose();
  }

  private static void drawFace(final Graphics2D g, final int size) {
    final double arc = size * 0.35;
    g.setColor(FACE_EDGE);
    g.fill(new RoundRectangle2D.Double(0, 0, size, size, arc, arc));
    g.setColor(FACE);
    g.fill(new RoundRectangle2D.Double(0.5, 0.5, size - 1.5, size - 1.5, arc, arc));
  }

  private static void drawPips(final Graphics2D g, final int number, final int size) {
    g.setColor(PIP);
    final double pip = size * 0.2;
    for (final Point2D center : pips(number)) {
      g.fill(
          new Ellipse2D.Double(
              center.getX() * size - pip / 2, center.getY() * size - pip / 2, pip, pip));
    }
  }

  /** As parts of the size of the die. */
  private static List<Point2D> pips(final int number) {
    final double near = 0.25;
    final double middle = 0.49;
    final double far = 0.73;
    final List<Point2D> pips = new ArrayList<>();
    if (number % 2 == 1) {
      pips.add(new Point2D.Double(middle, middle));
    }
    if (number > 1) {
      pips.add(new Point2D.Double(near, near));
      pips.add(new Point2D.Double(far, far));
    }
    if (number > 3) {
      pips.add(new Point2D.Double(far, near));
      pips.add(new Point2D.Double(near, far));
    }
    if (number == 6) {
      pips.add(new Point2D.Double(near, middle));
      pips.add(new Point2D.Double(far, middle));
    }
    return pips;
  }

  private static void drawNumber(
      final Graphics2D g, final int number, final int size, final Color color) {
    final double middle = size / 2.0;
    final float fontSize = size * (number > 9 ? 0.72f : 0.82f);
    final Shape text =
        new Font(Font.SANS_SERIF, Font.BOLD, 1)
            .deriveFont(fontSize)
            .createGlyphVector(g.getFontRenderContext(), String.valueOf(number))
            .getOutline();
    final Rectangle2D bounds = text.getBounds2D();
    // the fonts of some systems are wider
    final double scale = Math.min(1, WIDEST_NUMBER * size / bounds.getWidth());
    final AffineTransform toMiddle = AffineTransform.getTranslateInstance(middle, middle);
    toMiddle.scale(scale, scale);
    toMiddle.translate(-bounds.getCenterX(), -bounds.getCenterY());
    g.setColor(color);
    g.fill(toMiddle.createTransformedShape(text));
  }

  private static Shape polygon(final int corners, final double middle, final double radius) {
    final Path2D path = new Path2D.Double();
    for (int i = 0; i < corners; i++) {
      final Point2D corner = corner(i, corners, middle, radius);
      if (i == 0) {
        path.moveTo(corner.getX(), corner.getY());
      } else {
        path.lineTo(corner.getX(), corner.getY());
      }
    }
    path.closePath();
    return path;
  }

  /** The first one is at the top. */
  private static Point2D corner(
      final int index, final int corners, final double middle, final double radius) {
    final double angle = 2 * Math.PI * index / corners;
    return new Point2D.Double(middle + radius * Math.sin(angle), middle - radius * Math.cos(angle));
  }
}
