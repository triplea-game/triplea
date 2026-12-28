package games.strategy.triplea.ui.panels.map;

import games.strategy.engine.data.Territory;
import java.awt.Point;
import java.awt.event.MouseEvent;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.annotation.Nullable;

/**
 * Left-drag moves a battle odds card out of the way; a left-click without dragging opens it. Each
 * method returns true when the event was on a card, so the map must not handle it too. While units
 * are being moved, the cards leave clicks to the map, so a click on a card can end the move.
 */
final class BattleOddsCardMouseHandler {
  // below this a press-release counts as a click, so a shaky hand still opens the calculator
  private static final int DRAG_THRESHOLD = 4;
  private static final Point NOT_MOVED = new Point();

  private final Runnable repaint;
  private final BooleanSupplier movingUnits;
  private final Map<Territory, Point> offsets = new ConcurrentHashMap<>();
  private volatile List<BattleOddsCardDrawer.PlacedCard> placed = List.of();
  private @Nullable Consumer<Territory> clickListener;
  private @Nullable Territory pressedCard;
  private Point pressPoint = NOT_MOVED;
  private Point offsetAtPress = NOT_MOVED;
  private boolean dragged;

  BattleOddsCardMouseHandler(final Runnable repaint, final BooleanSupplier movingUnits) {
    this.repaint = repaint;
    this.movingUnits = movingUnits;
  }

  void setClickListener(final @Nullable Consumer<Territory> clickListener) {
    this.clickListener = clickListener;
  }

  void setPlaced(final List<BattleOddsCardDrawer.PlacedCard> placed) {
    this.placed = placed;
  }

  Point offsetOf(final Territory territory) {
    return offsets.getOrDefault(territory, NOT_MOVED);
  }

  void forgetOffsetsExcept(final Collection<Territory> territories) {
    offsets.keySet().retainAll(territories);
  }

  boolean mousePressed(final MouseEvent e) {
    // shift, ctrl and alt clicks select units on the map
    if (e.getButton() != MouseEvent.BUTTON1
        || otherButtonDown(e)
        || e.isShiftDown()
        || e.isControlDown()
        || e.isAltDown()
        || movingUnits.getAsBoolean()) {
      cancelDrag();
      return false;
    }
    final Optional<BattleOddsCardDrawer.PlacedCard> card =
        BattleOddsCardDrawer.cardAt(placed, e.getX(), e.getY());
    if (card.isEmpty()) {
      return false;
    }
    pressedCard = card.get().territory();
    pressPoint = e.getPoint();
    // start from where the card is drawn, so a card kept on screen follows the mouse at once
    final Point offset = offsetOf(pressedCard);
    final Point pushed = card.get().pushedIntoView();
    offsetAtPress = new Point(offset.x + pushed.x, offset.y + pushed.y);
    dragged = false;
    return true;
  }

  boolean mouseDragged(final MouseEvent e) {
    if (pressedCard == null) {
      return false;
    }
    if (otherButtonDown(e)) {
      cancelDrag();
      return false;
    }
    final int dx = e.getX() - pressPoint.x;
    final int dy = e.getY() - pressPoint.y;
    if (dragged || Math.abs(dx) > DRAG_THRESHOLD || Math.abs(dy) > DRAG_THRESHOLD) {
      dragged = true;
      offsets.put(pressedCard, new Point(offsetAtPress.x + dx, offsetAtPress.y + dy));
      repaint.run();
    }
    return true;
  }

  // another button joining in means the map is being panned (e.g. left+middle), not the card moved
  private static boolean otherButtonDown(final MouseEvent e) {
    return (e.getModifiersEx() & (MouseEvent.BUTTON2_DOWN_MASK | MouseEvent.BUTTON3_DOWN_MASK))
        != 0;
  }

  private void cancelDrag() {
    if (pressedCard != null && dragged) {
      offsets.put(pressedCard, offsetAtPress);
      repaint.run();
    }
    pressedCard = null;
  }

  boolean mouseReleased(final MouseEvent e) {
    if (pressedCard == null || e.getButton() != MouseEvent.BUTTON1) {
      return false;
    }
    final Territory card = pressedCard;
    pressedCard = null;
    if (!dragged && clickListener != null) {
      clickListener.accept(card);
    }
    return true;
  }
}
