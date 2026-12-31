package games.strategy.triplea.ui.panels.map;

import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import javax.annotation.Nullable;

/**
 * Where a battle card is: on the side of the fight where it hides the fewest units of the battle,
 * or where the player dragged it. Moves along with the map. The lower left corner stays when the
 * player hides the dice, as the buttons are there.
 */
final class BattleCardSpot {
  /**
   * In screen pixels.
   *
   * @param bounds the territory's own places for units
   * @param units also those lined up beside the territory when it is full, and those lost since
   */
  record Fight(Rectangle2D bounds, List<Rectangle2D> units, Point2D arrowTarget) {}

  private enum Side {
    RIGHT,
    LEFT,
    ABOVE,
    BELOW
  }

  private static final int GAP_FROM_FIGHT = 34;
  private static final int GAP_ABOVE_UNITS = 4;

  private List<Rectangle> unitsOnMap = List.of();
  private @Nullable Side side;
  private @Nullable Rectangle2D fightAtLastChoice;
  private @Nullable Dimension viewport;
  private @Nullable Object layout;
  private Dimension largest = new Dimension();
  private @Nullable Dimension firstSize;
  // of the lower left corner
  private @Nullable Point offsetFromAnchor;
  // on the screen, while the mouse holds the card
  private @Nullable Point heldAt;
  // the one row of a finished battle
  private @Nullable Dimension rowSize;
  private Point rowMovedBy = new Point();
  private Point rowMovedByAtPress = rowMovedBy;
  private boolean rowDragged;
  // from where the row would be to where the view has room for it
  private Point rowMovedIntoView = new Point();
  private boolean opensUp = true;

  /** Keeps the most units seen, so that losses don't move the card. */
  List<Rectangle> rememberUnits(final List<Rectangle> drawnNow) {
    if (drawnNow.size() > unitsOnMap.size()) {
      unitsOnMap = List.copyOf(drawnNow);
    }
    return unitsOnMap;
  }

  /** The card has the largest size that it can need in its battle, from the start. */
  Dimension keepSize(
      final Dimension needed,
      final Dimension viewport,
      final Object layout,
      final Supplier<Dimension> largestInBattle) {
    if (!viewport.equals(this.viewport)) {
      this.viewport = viewport;
      this.layout = layout;
      largest = largestInBattle.get();
      firstSize = null;
      fightAtLastChoice = null;
    } else if (!layout.equals(this.layout)) {
      this.layout = layout;
      final Dimension size = largestInBattle.get();
      largest = new Dimension(Math.max(largest.width, size.width), size.height);
    }
    largest =
        new Dimension(
            Math.max(largest.width, needed.width), Math.max(largest.height, needed.height));
    return largest;
  }

  /**
   * @param middle how far below its top a card beside the fight is level with it
   * @param anchor the point near the fight that a dragged card keeps its distance from
   * @param keepInView moves a card that would be partly outside the view
   */
  Rectangle place(
      final Dimension size,
      final int middle,
      final Fight fight,
      final Point anchor,
      final UnaryOperator<Rectangle> keepInView) {
    if (heldAt != null) {
      // the map can scroll or zoom below a card that is being dragged
      offsetFromAnchor = new Point(heldAt.x - anchor.x, heldAt.y + size.height - anchor.y);
    }
    if (offsetFromAnchor != null) {
      final Point location =
          new Point(anchor.x + offsetFromAnchor.x, anchor.y + offsetFromAnchor.y - size.height);
      return keepInView.apply(new Rectangle(location, size));
    }
    if (firstSize == null) {
      firstSize = size;
    }
    if (!fight.bounds().equals(fightAtLastChoice)) {
      fightAtLastChoice = fight.bounds();
      side = chooseSide(size, middle, fight, keepInView);
    }
    return keepInView.apply(beside(side, size, middle, fight.bounds()));
  }

  private Side chooseSide(
      final Dimension size,
      final int middle,
      final Fight fight,
      final UnaryOperator<Rectangle> keepInView) {
    return Stream.of(Side.values())
        .min(
            Comparator.comparingLong(
                    (final Side s) ->
                        unitsHidden(
                            keepInView.apply(beside(s, size, middle, fight.bounds())), fight))
                .thenComparing(s -> s != side))
        .orElseThrow();
  }

  private static long unitsHidden(final Rectangle card, final Fight fight) {
    final List<Rectangle2D> units =
        fight.units().isEmpty() ? List.of(fight.bounds()) : fight.units();
    return units.stream().filter(card::intersects).count();
  }

  private Rectangle beside(
      final Side side, final Dimension size, final int middle, final Rectangle2D fight) {
    final double left =
        switch (side) {
          case RIGHT -> fight.getMaxX() + GAP_FROM_FIGHT;
          case LEFT -> fight.getMinX() - GAP_FROM_FIGHT - firstSize.width;
          case BELOW, ABOVE -> fight.getCenterX() - firstSize.width / 2.0;
        };
    final double bottom =
        switch (side) {
          case RIGHT, LEFT -> fight.getCenterY() + firstSize.height - middle;
          case BELOW -> fight.getMaxY() + GAP_FROM_FIGHT + firstSize.height;
          case ABOVE -> fight.getMinY() - GAP_FROM_FIGHT;
        };
    return new Rectangle(new Point((int) left, (int) bottom - size.height), size);
  }

  /**
   * Above the units, or where the player dragged it. It keeps its size, as the text in it changes
   * when the player looks at earlier rolls.
   */
  Rectangle placeRow(final Dimension size, final Rectangle2D fight, final Dimension viewport) {
    if (rowSize == null) {
      rowSize = size;
    }
    final Rectangle row =
        new Rectangle(
            (int) fight.getCenterX() - rowSize.width / 2 + rowMovedBy.x,
            (int) fight.getMinY() - rowSize.height - GAP_ABOVE_UNITS + rowMovedBy.y,
            rowSize.width,
            rowSize.height);
    if (fight.intersects(0, 0, viewport.width, viewport.height)) {
      final Point wanted = row.getLocation();
      moveIntoView(row, viewport);
      rowMovedIntoView = new Point();
      rowMoved(row.x - wanted.x, row.y - wanted.y);
    }
    return row;
  }

  /** Up if there is room, so that the card doesn't hide the units below its row. */
  boolean chooseWayToOpen(final Rectangle row, final Dimension viewport) {
    final int roomAbove = row.y - MapCardStyle.VIEW_MARGIN;
    opensUp = roomAbove >= largest.height || roomAbove >= viewport.height - row.getMaxY();
    return opensUp;
  }

  /** The row stays where it is, at the bottom or the top of the card, unless the view is small. */
  Rectangle placeAround(final Rectangle row, final Dimension size, final Dimension viewport) {
    final Rectangle card =
        new Rectangle(
            (int) row.getCenterX() - size.width / 2,
            opensUp ? row.y + row.height - size.height : row.y,
            size.width,
            size.height);
    if (row.intersects(new Rectangle(viewport))) {
      final int y = card.y;
      moveIntoView(card, viewport);
      row.y += card.y - y;
      rowMoved(0, card.y - y);
      row.x = Math.clamp(row.x, card.x, card.x + Math.max(0, card.width - row.width));
    }
    return card;
  }

  private void rowMoved(final int dx, final int dy) {
    rowMovedIntoView.translate(dx, dy);
    if (rowDragged) {
      rowMovedBy.translate(dx, dy);
      rowMovedIntoView = new Point();
    }
  }

  private static void moveIntoView(final Rectangle bounds, final Dimension viewport) {
    final int margin = MapCardStyle.VIEW_MARGIN;
    bounds.setLocation(
        Math.clamp(bounds.x, margin, Math.max(margin, viewport.width - bounds.width - margin)),
        Math.clamp(bounds.y, margin, Math.max(margin, viewport.height - bounds.height - margin)));
  }

  void holdRow() {
    rowMovedByAtPress =
        new Point(rowMovedBy.x + rowMovedIntoView.x, rowMovedBy.y + rowMovedIntoView.y);
  }

  void dragRow(final int dx, final int dy) {
    rowDragged = true;
    rowMovedBy = new Point(rowMovedByAtPress.x + dx, rowMovedByAtPress.y + dy);
  }

  void holdAt(final Point locationOnScreen) {
    heldAt = locationOnScreen;
  }

  void letGo() {
    heldAt = null;
    rowDragged = false;
  }
}
