package games.strategy.triplea.planner;

import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * A number on the map that tells in which turn units get there. The one at the end of a trip takes
 * clicks, and has more buttons while the mouse is on it.
 *
 * @param turn Empty if the units can't get there.
 * @param position On the unscaled map.
 */
record Badge(PlannedTrip trip, Optional<Integer> turn, Point2D position, boolean isEnd) {
  static final int SIZE = 22;

  /** The buttons, from left to right. */
  enum Button {
    NUMBER,
    PLAN_ON,
    REMOVE
  }

  /** The badge and the button that the mouse is on. */
  record Hit(Badge badge, Button button) {}

  /** Places the badges of each territory in a column under its center. */
  static List<Badge> placeBadges(
      final List<PlannedTrip> trips,
      final Function<String, Point2D> centers,
      final double mapScale) {
    final Map<String, Integer> badgesByTerritory = new HashMap<>();
    final List<Badge> badges = new ArrayList<>();
    for (final PlannedTrip trip : trips) {
      final List<String> route = trip.move().route();
      final Map<Integer, Integer> turnsByStep = new HashMap<>();
      trip.stops().forEach(stop -> turnsByStep.put(stop.step(), stop.turn()));
      for (int step = 1; step < route.size(); step++) {
        final boolean isEnd = step == route.size() - 1;
        if (isEnd || turnsByStep.containsKey(step)) {
          final String territory = route.get(step);
          final int row = badgesByTerritory.merge(territory, 1, Integer::sum);
          final Point2D center = centers.apply(territory);
          badges.add(
              new Badge(
                  trip,
                  Optional.ofNullable(turnsByStep.get(step)),
                  new Point2D.Double(center.getX(), center.getY() + row * (SIZE + 2) / mapScale),
                  isEnd));
        }
      }
    }
    return badges;
  }

  /**
   * Finds what the mouse is on.
   *
   * @param hovered The badge the mouse was on, whose buttons can cover other badges.
   */
  static Optional<Hit> findHit(
      final List<Badge> badges,
      final Optional<Badge> hovered,
      final Point2D mouse,
      final double mapScale) {
    return hovered
        .filter(badges::contains)
        .flatMap(badge -> badge.findButton(mouse, mapScale, Button.values().length))
        .or(
            () ->
                badges.stream()
                    .filter(Badge::isEnd)
                    .flatMap(badge -> badge.findButton(mouse, mapScale, 1).stream())
                    .findFirst());
  }

  private Optional<Hit> findButton(
      final Point2D mouse, final double mapScale, final int buttonCount) {
    final double x = (mouse.getX() - position.getX()) * mapScale + SIZE / 2.0;
    final double y = (mouse.getY() - position.getY()) * mapScale + SIZE / 2.0;
    return x >= 0 && x < buttonCount * SIZE && y >= 0 && y < SIZE
        ? Optional.of(new Hit(this, Button.values()[(int) x / SIZE]))
        : Optional.empty();
  }
}
