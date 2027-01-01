package games.strategy.triplea.ui.panels.map;

import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Rectangle2D;

/** The gear that opens a card's options on the map, about 14 pixels across. */
final class CardGear {
  static final int SIZE = 14;

  private CardGear() {}

  static Shape centeredAt(final double x, final double y) {
    final Area gear = new Area(new Ellipse2D.Double(x - 5, y - 5, 10, 10));
    final int teeth = 8;
    for (int i = 0; i < teeth; i++) {
      gear.add(
          new Area(
              AffineTransform.getRotateInstance(2 * Math.PI * i / teeth, x, y)
                  .createTransformedShape(new Rectangle2D.Double(x - 1.4, y - 7.2, 2.8, 4))));
    }
    gear.subtract(new Area(new Ellipse2D.Double(x - 2.2, y - 2.2, 4.4, 4.4)));
    return gear;
  }
}
