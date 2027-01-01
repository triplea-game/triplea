package games.strategy.triplea.ui.panels.map;

import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.geom.Point2D;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** Finds a spot for a battle odds card where it hides no units, close to those in the battle. */
final class BattleOddsCardPlacer {
  private static final int GAP = 4;
  private static final int VIEW_MARGIN = 4;

  /** How far from the units a card may go in search of a free spot. */
  private static final int MAX_DISTANCE = 160;

  private static final int SEARCH_STEP = 10;

  /**
   * The surroundings of a battle, in pixels of the whole map at its current zoom. Unlike pixels of
   * the screen, they stay the same while the map scrolls, and so does the spot found.
   *
   * @param outline The border of the territory.
   * @param unitsHere Where the units in the territory are drawn, one rectangle per stack.
   * @param otherUnits The same for all other territories.
   */
  record Site(
      Point2D center, Shape outline, List<Rectangle> unitsHere, List<Rectangle> otherUnits) {

    /** The area around the units in the territory, or its center if none are drawn. */
    Rectangle battle() {
      return unitsHere.stream()
          .reduce(Rectangle::union)
          .orElseGet(() -> new Rectangle((int) center.getX(), (int) center.getY(), 0, 0));
    }
  }

  private BattleOddsCardPlacer() {}

  /**
   * Prefers the place below the units, then the corners of the territory, then the free spot
   * nearest to the units. On a crowded map without one, picks the spot that hides the least.
   *
   * @param view The visible part of the map.
   * @return The top left corner of the card.
   */
  static Point place(
      final Dimension card,
      final Site site,
      final Collection<Rectangle> otherCards,
      final Rectangle view) {
    final Rectangle battle = site.battle();
    final Rectangle searched = new Rectangle(battle);
    searched.grow(MAX_DISTANCE + card.width, MAX_DISTANCE + card.height);
    searched.add(site.outline().getBounds());
    final List<Rectangle> obstacles =
        Stream.of(site.unitsHere(), site.otherUnits(), otherCards)
            .flatMap(Collection::stream)
            .filter(searched::intersects)
            .toList();
    final Point below =
        new Point((int) battle.getCenterX() - card.width / 2, battle.y + battle.height + GAP);
    return Stream.concat(Stream.of(below), corners(card, site.outline()))
        .map(place -> keepInView(place, card, view, site.center()))
        .filter(place -> hiddenArea(place.x, place.y, card, obstacles) == 0)
        .findFirst()
        .or(() -> findNearest(card, site, battle, obstacles, view))
        .orElseGet(() -> keepInView(below, card, view, site.center()));
  }

  private static Stream<Point> corners(final Dimension card, final Shape outline) {
    final Rectangle territory = outline.getBounds();
    final int left = territory.x + GAP;
    final int right = territory.x + territory.width - card.width - GAP;
    final int top = territory.y + GAP;
    final int bottom = territory.y + territory.height - card.height - GAP;
    return Stream.of(
            new Point(right, bottom),
            new Point(left, bottom),
            new Point(right, top),
            new Point(left, top))
        // the territory may not reach into the corners of the box around it
        .filter(corner -> outline.contains(new Rectangle(corner, card)));
  }

  /** Empty if no spot near the battle is in view. */
  private static Optional<Point> findNearest(
      final Dimension card,
      final Site site,
      final Rectangle battle,
      final List<Rectangle> obstacles,
      final Rectangle view) {
    Point best = null;
    long bestHidden = Long.MAX_VALUE;
    double bestDistance = Double.MAX_VALUE;
    for (int y = battle.y - card.height - MAX_DISTANCE;
        y <= battle.y + battle.height + MAX_DISTANCE;
        y += SEARCH_STEP) {
      for (int x = battle.x - card.width - MAX_DISTANCE;
          x <= battle.x + battle.width + MAX_DISTANCE;
          x += SEARCH_STEP) {
        final double distance =
            Math.hypot(
                x + card.width / 2.0 - battle.getCenterX(),
                y + card.height / 2.0 - battle.getCenterY());
        if (bestHidden == 0 && distance >= bestDistance
            || !isInView(x, y, card, view, site.center())) {
          continue;
        }
        final long hidden = hiddenArea(x, y, card, obstacles);
        if (hidden < bestHidden || (hidden == bestHidden && distance < bestDistance)) {
          best = new Point(x, y);
          bestHidden = hidden;
          bestDistance = distance;
        }
      }
    }
    return Optional.ofNullable(best);
  }

  private static long hiddenArea(
      final int x, final int y, final Dimension card, final List<Rectangle> obstacles) {
    long area = 0;
    for (final Rectangle obstacle : obstacles) {
      final int width =
          Math.min(x + card.width, obstacle.x + obstacle.width) - Math.max(x, obstacle.x);
      final int height =
          Math.min(y + card.height, obstacle.y + obstacle.height) - Math.max(y, obstacle.y);
      if (width > 0 && height > 0) {
        area += (long) width * height;
      }
    }
    return area;
  }

  private static boolean isInView(
      final int x,
      final int y,
      final Dimension card,
      final Rectangle view,
      final Point2D territoryCenter) {
    final Point place = new Point(x, y);
    return place.equals(keepInView(place, card, view, territoryCenter));
  }

  /**
   * Slides a card back inside the view when its territory is on screen; cards of off-screen
   * territories stay off screen with them.
   */
  static Point keepInView(
      final Point place, final Dimension card, final Rectangle view, final Point2D center) {
    return new Point(
        view.x + keepInView(place.x - view.x, card.width, view.width, center.getX() - view.x),
        view.y + keepInView(place.y - view.y, card.height, view.height, center.getY() - view.y));
  }

  private static int keepInView(
      final int start, final int size, final int viewSize, final double territoryCenter) {
    if (territoryCenter < 0 || territoryCenter > viewSize) {
      return start;
    }
    return Math.clamp(start, VIEW_MARGIN, Math.max(VIEW_MARGIN, viewSize - size - VIEW_MARGIN));
  }
}
