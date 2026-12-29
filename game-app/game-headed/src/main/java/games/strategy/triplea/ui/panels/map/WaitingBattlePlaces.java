package games.strategy.triplea.ui.panels.map;

import games.strategy.engine.data.Territory;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.geom.Rectangle2D;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.DoubleStream;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Where the cards of the waiting battles are: close to their units, but if there is room not on top
 * of units that fight or of each other. A card stays where it is while others go. All in screen
 * pixels from the corner of the map, so that the cards move along with it.
 */
final class WaitingBattlePlaces {
  /**
   * @param units where they are drawn, or the middle of the territory
   */
  record Fight(Territory territory, Dimension card, List<Rectangle2D> units) {}

  private static final int DIRECTIONS = 16;
  private static final int[] GAPS = {14, 30, 60, 100, 150, 210};
  // a card rather goes this many pixels further away than cover a pixel
  private static final double COVERED_CARD = 0.4;
  private static final double COVERED_UNIT = 0.25;

  private final Map<Territory, Rectangle> places = new HashMap<>();
  private double scale;

  void clear() {
    places.clear();
  }

  Map<Territory, Rectangle> of(
      final List<Fight> fights, final double scale, final Dimension mapSize) {
    if (scale != this.scale) {
      places.clear();
      this.scale = scale;
    }
    // the text on a card changes when the battle it waited for is over
    fights.forEach(
        fight ->
            places.computeIfPresent(
                fight.territory(),
                (territory, place) -> new Rectangle(place.getLocation(), fight.card())));
    places.keySet().retainAll(fights.stream().map(Fight::territory).toList());
    final List<Fight> added =
        fights.stream().filter(fight -> !places.containsKey(fight.territory())).toList();
    // again, now that all the others have a place
    for (int round = 0; round < 2; round++) {
      for (final Fight fight : added) {
        places.put(fight.territory(), choose(fight, fights, mapSize));
      }
    }
    return places;
  }

  private Rectangle choose(final Fight fight, final List<Fight> fights, final Dimension mapSize) {
    final Rectangle2D units = fight.units().stream().reduce(Rectangle2D::createUnion).orElseThrow();
    final Rectangle map = new Rectangle(mapSize);
    return IntStream.of(GAPS)
        .boxed()
        .flatMap(gap -> around(units, fight.card(), gap))
        .min(Comparator.comparingDouble(card -> cost(card, fight, units, fights, map)))
        .orElseThrow();
  }

  private static Stream<Rectangle> around(
      final Rectangle2D units, final Dimension card, final int gap) {
    return IntStream.range(0, DIRECTIONS)
        .mapToObj(
            direction -> {
              final double angle = 2 * Math.PI * direction / DIRECTIONS;
              final double x = side(Math.cos(angle)) * (units.getWidth() + card.width + 2 * gap);
              final double y = side(Math.sin(angle)) * (units.getHeight() + card.height + 2 * gap);
              return new Rectangle(
                  (int) (units.getCenterX() + (x - card.width) / 2),
                  (int) (units.getCenterY() + (y - card.height) / 2),
                  card.width,
                  card.height);
            });
  }

  /** Follows the edge of a square instead of a circle, which gets closer to the units. */
  private static double side(final double onCircle) {
    return Math.clamp(onCircle * Math.sqrt(2), -1, 1);
  }

  private double cost(
      final Rectangle card,
      final Fight fight,
      final Rectangle2D units,
      final List<Fight> fights,
      final Rectangle map) {
    final double cardsCovered =
        places.entrySet().stream()
            .filter(other -> !other.getKey().equals(fight.territory()))
            .mapToDouble(other -> overlap(card, other.getValue()))
            .sum();
    final double unitsCovered =
        fights.stream()
            .flatMap(other -> other.units().stream())
            .mapToDouble(unit -> overlap(card, unit))
            .sum();
    final double outside = area(card) - overlap(card, map);
    return DoubleStream.of(
            COVERED_CARD * (cardsCovered + outside),
            COVERED_UNIT * unitsCovered,
            Math.hypot(
                card.getCenterX() - units.getCenterX(), card.getCenterY() - units.getCenterY()))
        .sum();
  }

  private static double overlap(final Rectangle2D one, final Rectangle2D other) {
    return one.intersects(other) ? area(one.createIntersection(other)) : 0;
  }

  private static double area(final Rectangle2D rectangle) {
    return rectangle.getWidth() * rectangle.getHeight();
  }
}
