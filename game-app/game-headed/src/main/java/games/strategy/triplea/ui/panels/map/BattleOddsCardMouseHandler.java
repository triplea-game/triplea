package games.strategy.triplea.ui.panels.map;

import games.strategy.engine.data.Territory;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.annotation.Nullable;

/**
 * A left-click on a battle odds card opens it. Each method returns true when the event was on a
 * card, so the map must not handle it too. While units are being moved, the cards leave clicks to
 * the map, so a click on a card can end the move.
 */
final class BattleOddsCardMouseHandler {
  private final BooleanSupplier movingUnits;
  private volatile List<BattleOddsCardDrawer.PlacedCard> placed = List.of();
  private @Nullable Consumer<Territory> clickListener;
  private @Nullable Territory pressedCard;

  BattleOddsCardMouseHandler(final BooleanSupplier movingUnits) {
    this.movingUnits = movingUnits;
  }

  void setClickListener(final @Nullable Consumer<Territory> clickListener) {
    this.clickListener = clickListener;
  }

  void setPlaced(final List<BattleOddsCardDrawer.PlacedCard> placed) {
    this.placed = placed;
  }

  boolean mousePressed(final MouseEvent e) {
    if (e.getButton() != MouseEvent.BUTTON1 || movingUnits.getAsBoolean()) {
      pressedCard = null;
      return false;
    }
    final Optional<Territory> card = BattleOddsCardDrawer.cardAt(placed, e.getX(), e.getY());
    pressedCard = card.orElse(null);
    return card.isPresent();
  }

  boolean mouseReleased(final MouseEvent e) {
    if (pressedCard == null || e.getButton() != MouseEvent.BUTTON1) {
      return false;
    }
    final Territory card = pressedCard;
    pressedCard = null;
    if (clickListener != null) {
      clickListener.accept(card);
    }
    return true;
  }
}
