package games.strategy.triplea.ui.panels.map;

import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.ui.panels.map.BattleCardDrawer.AnswerButton;
import games.strategy.triplea.ui.panels.map.BattleCardDrawer.CardButton;
import games.strategy.triplea.ui.panels.map.BattleCardDrawer.CloseButton;
import games.strategy.triplea.ui.panels.map.BattleCardDrawer.Hint;
import games.strategy.triplea.ui.panels.map.BattleCardDrawer.ListedBattle;
import games.strategy.triplea.ui.panels.map.BattleCardDrawer.OldestButton;
import games.strategy.triplea.ui.panels.map.BattleCardDrawer.PlacedCard;
import games.strategy.triplea.ui.panels.map.BattleCardDrawer.ScrollButton;
import games.strategy.triplea.ui.panels.map.BattleCardDrawer.ScrolledLosses;
import java.awt.Point;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;
import javax.annotation.Nullable;

/**
 * A left-click on a battle card answers its question, or goes back and forward a roll. So do the
 * left and right arrow keys, up and down go by round, and page up and down by battle, while the
 * card asks something, the mouse is on it or it is held on an earlier roll, or a battle between
 * others plays; else, or with Ctrl, the arrows scroll the map. Enter presses the highlighted button
 * of a card that asks something, which is its main button until tab moves on to another, or goes
 * from an earlier roll to the newest. Space always presses the main button, but does nothing when
 * the units can leave the battle, and skips a battle between others. The mouse over a card keeps it
 * from fading. A card can be dragged by any part that is not a button. The wheel scrolls a list of
 * units that is too long for the screen. Other clicks on a card do nothing. While units are being
 * moved, clicks and keys go to the map. Methods return true when the event was for a card, so the
 * map must not handle it too.
 */
final class BattleCardControls {
  // the second click of a double-click is not for a question that only just came up
  static final int NEW_ANSWER_WAITS_MS = 400;
  private static final Object TOO_SOON = new Object();

  private final Runnable repaint;
  private final BooleanSupplier movingUnits;
  private final BattleStory story;
  private final LongSupplier clock;
  private List<PlacedCard> placed = List.of();
  private Point mouse = new Point(-1, -1);
  private boolean pressed;
  private final Set<Integer> buttonsPressedOnCard = new HashSet<>();
  private @Nullable Object pressedButton;
  private @Nullable BattleCard pressedCard;
  private @Nullable BattleCardSpot pressedSpot;
  private Point pressPoint = new Point();
  private Point cardAtPress = new Point();
  private boolean dragged;
  private final Map<BattleCard, BattleCardSpot> spots = new HashMap<>();
  private final Map<AnswerButton, Long> answersShownSince = new HashMap<>();
  private final KeyPresses keyPresses;
  private final Set<Integer> keysForCard = new HashSet<>();
  private @Nullable BattleQuestion highlightedIn;
  private @Nullable Object highlightedButton;

  BattleCardControls(
      final Runnable repaint,
      final BooleanSupplier movingUnits,
      final BattleStory story,
      final LongSupplier clock) {
    this.repaint = repaint;
    this.movingUnits = movingUnits;
    this.story = story;
    this.clock = clock;
    keyPresses = new KeyPresses(clock);
  }

  void setPlaced(final List<PlacedCard> placed) {
    this.placed = placed;
    final Set<AnswerButton> answers =
        placed.stream()
            .flatMap(card -> card.buttons().stream())
            .map(CardButton::key)
            .filter(AnswerButton.class::isInstance)
            .map(AnswerButton.class::cast)
            .collect(Collectors.toSet());
    answersShownSince.keySet().retainAll(answers);
    answers.forEach(answer -> answersShownSince.putIfAbsent(answer, clock.getAsLong()));
    updateHover();
  }

  /** The spots of hidden cards are kept. */
  void forgetSpotsOfOthers(final List<BattleCard> cards) {
    spots.keySet().retainAll(cards);
  }

  BattleCardSpot spotOf(final BattleCard card) {
    return spots.computeIfAbsent(card, c -> new BattleCardSpot());
  }

  List<PlacedCard> getPlaced() {
    return placed;
  }

  boolean mousePressed(final MouseEvent e) {
    final boolean onCard = !movingUnits.getAsBoolean() && cardAt(e.getPoint()).isPresent();
    pressed =
        onCard
            && e.getButton() == MouseEvent.BUTTON1
            && !e.isShiftDown()
            && !e.isControlDown()
            && !e.isAltDown();
    if (onCard) {
      buttonsPressedOnCard.add(e.getButton());
    } else {
      buttonsPressedOnCard.remove(e.getButton());
    }
    pressedButton =
        buttonAt(e.getPoint())
            .map(CardButton::key)
            .map(key -> isTooSoon(key) ? TOO_SOON : key)
            .orElse(null);
    letGo();
    final Optional<PlacedCard> card = cardAt(e.getPoint());
    pressedCard = card.map(PlacedCard::card).orElse(null);
    final boolean draggable = pressedButton == null || pressedButton instanceof CloseButton;
    if (pressed && draggable && !isOnHistoryButton(card.orElseThrow(), e.getPoint())) {
      pressedSpot = spotOf(card.get().card());
      pressedSpot.holdRow();
      pressPoint = e.getPoint();
      cardAtPress = card.get().bounds().getLocation();
    }
    dragged = false;
    return onCard;
  }

  private boolean isTooSoon(final Object button) {
    return button instanceof final AnswerButton answer
        && clock.getAsLong() < answersShownSince.get(answer) + NEW_ANSWER_WAITS_MS;
  }

  private static boolean isOnHistoryButton(final PlacedCard card, final Point point) {
    return card.back().contains(point) || card.forward().contains(point);
  }

  private void letGo() {
    if (pressedSpot != null) {
      pressedSpot.letGo();
      pressedSpot = null;
    }
  }

  boolean mouseDragged(final MouseEvent e) {
    if (pressedSpot == null) {
      return false;
    }
    if (BattleOddsCardMouseHandler.otherButtonDown(e)) {
      letGo();
      return false;
    }
    final int dx = e.getX() - pressPoint.x;
    final int dy = e.getY() - pressPoint.y;
    dragged |= Math.max(Math.abs(dx), Math.abs(dy)) > BattleOddsCardMouseHandler.DRAG_THRESHOLD;
    if (dragged) {
      mouse = e.getPoint();
      if (pressedCard.isBadge() || pressedCard.isOpenedAgain()) {
        pressedSpot.dragRow(dx, dy);
      } else {
        pressedSpot.holdAt(new Point(cardAtPress.x + dx, cardAtPress.y + dy));
      }
      repaint.run();
    }
    return true;
  }

  boolean mouseReleased(final MouseEvent e) {
    final boolean wasPressedOnCard = buttonsPressedOnCard.remove(e.getButton());
    if (!pressed || e.getButton() != MouseEvent.BUTTON1) {
      return wasPressedOnCard;
    }
    pressed = false;
    letGo();
    if (dragged) {
      return true;
    }
    // battles that play by themselves can move or replace what is under the mouse during a click
    if (pressedButton instanceof final ListedBattle listed) {
      story.openOnMap(listed.card(), clock.getAsLong());
      repaint.run();
      return true;
    }
    if (pressedButton instanceof final OldestButton oldest) {
      story.goToOldest(oldest.card(), clock.getAsLong());
      repaint.run();
      return true;
    }
    cardAt(e.getPoint())
        .ifPresent(
            placedCard -> {
              final BattleCard card = placedCard.card();
              if (card.isBadge()) {
                if (card == pressedCard) {
                  story.open(card, clock.getAsLong());
                }
              } else if (placedCard.back().contains(e.getPoint())) {
                story.stepBack(card, clock.getAsLong());
              } else if (placedCard.forward().contains(e.getPoint())) {
                story.stepForward(card, clock.getAsLong());
              } else {
                // a question can come up under a mouse button that is already down
                buttonAt(e.getPoint())
                    .filter(button -> button.key().equals(pressedButton))
                    .ifPresent(button -> button.action().run());
              }
              repaint.run();
            });
    return true;
  }

  boolean mouseWheelMoved(final MouseWheelEvent e) {
    final Optional<ScrolledLosses> losses =
        cardAt(e.getPoint()).stream().flatMap(card -> card.scrolledLosses().stream()).findFirst();
    if (e.isControlDown() || e.isShiftDown() || losses.isEmpty()) {
      return false;
    }
    if (e.getWheelRotation() != 0) {
      losses.get().scroll(e.getWheelRotation());
      repaint.run();
    }
    return true;
  }

  boolean keyPressed(final KeyEvent e) {
    final boolean isNew = keyPresses.isNew(e);
    if (isButtonKey(e.getKeyCode())) {
      return buttonKeyPressed(e, isNew);
    }
    if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
      return closeFinished();
    }
    final Optional<BattleCard> card = cardForKeys();
    if (card.isEmpty() && isNew && opensLatestFinished(e)) {
      keysForCard.add(e.getKeyCode());
      repaint.run();
      return true;
    }
    if (e.isControlDown() || movingUnits.getAsBoolean() || card.isEmpty()) {
      // the card may let go of the keys while one is still down, which must not scroll the map
      return keysForCard.contains(e.getKeyCode());
    }
    final long now = clock.getAsLong();
    final boolean acrossBattles =
        e.isShiftDown() && ClientSetting.stepAcrossBattles.getValueOrThrow();
    switch (e.getKeyCode()) {
      case KeyEvent.VK_LEFT -> {
        if (acrossBattles) {
          story.stepBackAcrossBattles(card.get(), now);
        } else {
          story.stepBack(card.get(), now);
        }
      }
      case KeyEvent.VK_RIGHT -> {
        if (acrossBattles) {
          story.stepForwardAcrossBattles(card.get(), now);
        } else {
          story.stepForward(card.get(), now);
        }
      }
      case KeyEvent.VK_PAGE_UP -> story.goToBattleBefore(card.get(), now);
      case KeyEvent.VK_PAGE_DOWN -> story.goToBattleAfter(card.get(), now);
      case KeyEvent.VK_HOME -> story.goToOldest(card.get(), now);
      case KeyEvent.VK_END -> card.get().goToNewest(now);
      case KeyEvent.VK_UP -> story.stepBackRound(card.get(), now);
      case KeyEvent.VK_DOWN -> story.stepForwardRound(card.get(), now);
      default -> {
        return false;
      }
    }
    keysForCard.add(e.getKeyCode());
    repaint.run();
    return true;
  }

  private boolean opensLatestFinished(final KeyEvent e) {
    return e.getKeyCode() == KeyEvent.VK_PAGE_UP
        && !e.isControlDown()
        && !movingUnits.getAsBoolean()
        && placed.stream().anyMatch(card -> card.card().isBadge())
        && story.goToLatestFinished(clock.getAsLong());
  }

  private boolean closeFinished() {
    final List<BattleCard> finished =
        placed.stream()
            .map(PlacedCard::card)
            .filter(card -> card.isOpenedAgain() || card.isWaitingToBeClosed())
            .toList();
    finished.forEach(BattleCard::close);
    if (!finished.isEmpty()) {
      repaint.run();
    }
    return !finished.isEmpty();
  }

  static boolean isButtonKey(final int keyCode) {
    return keyCode == KeyEvent.VK_ENTER
        || keyCode == KeyEvent.VK_SPACE
        || keyCode == KeyEvent.VK_TAB;
  }

  static boolean isPlainButtonKey(final KeyEvent e) {
    return isButtonKey(e.getKeyCode())
        && !e.isControlDown()
        && !e.isAltDown()
        && !e.isMetaDown()
        && (!e.isShiftDown() || e.getKeyCode() == KeyEvent.VK_TAB);
  }

  private boolean buttonKeyPressed(final KeyEvent e, final boolean isNew) {
    final boolean tab = e.getKeyCode() == KeyEvent.VK_TAB;
    if (!isPlainButtonKey(e) || movingUnits.getAsBoolean()) {
      return keysForCard.contains(e.getKeyCode());
    }
    final Optional<BattleCard> inStory = tab ? Optional.empty() : cardInStory(e.getKeyCode());
    if (inStory.isPresent()) {
      keysForCard.add(e.getKeyCode());
      if (isNew) {
        if (e.getKeyCode() == KeyEvent.VK_ENTER) {
          inStory.get().goToNewest(clock.getAsLong());
        } else if (inStory.get().isWatched()) {
          story.skip(inStory.get(), clock.getAsLong());
        }
        repaint.run();
      }
      return true;
    }
    if (askingCard().isEmpty()) {
      final Optional<BattleCard> held = tab ? Optional.empty() : heldCard();
      if (held.isPresent()) {
        keysForCard.add(e.getKeyCode());
        if (isNew && e.getKeyCode() == KeyEvent.VK_ENTER) {
          held.get().goToNewest(clock.getAsLong());
          repaint.run();
        }
        return true;
      }
      return keysForCard.contains(e.getKeyCode());
    }
    keysForCard.add(e.getKeyCode());
    if (tab) {
      moveHighlight(e.isShiftDown() ? -1 : 1);
    } else if (isNew) {
      // a key that is still down must not answer the next question too
      (e.getKeyCode() == KeyEvent.VK_SPACE ? getButtonForSpace() : getHighlighted())
          .filter(button -> !isTooSoon(button.key()) && isPressedByKeys(button))
          .ifPresent(button -> button.action().run());
    }
    repaint.run();
    return true;
  }

  /** The one the player looks back at, or for the space key also one that plays by itself. */
  private Optional<BattleCard> cardInStory(final int keyCode) {
    return story
        .getLookedAt()
        .or(() -> story.getPlaying().filter(BattleCard::isHeld))
        .or(() -> keyCode == KeyEvent.VK_SPACE ? story.getPlaying() : Optional.empty());
  }

  private void moveHighlight(final int step) {
    final List<CardButton> buttons = buttonsForKeys();
    final BattleQuestion question =
        askingCard().orElseThrow().card().getOpenQuestion().orElseThrow();
    final int highlighted = getHighlighted().map(buttons::indexOf).orElse(-1);
    highlightedButton =
        highlighted < 0
            ? new AnswerButton(question.getSuggestedAnswer())
            : buttons.get(Math.floorMod(highlighted + step, buttons.size())).key();
    highlightedIn = question;
  }

  /**
   * The button that enter presses. Each question starts with its main button. Nothing is
   * highlighted when the player moved on to a unit that is then scrolled away.
   */
  Optional<CardButton> getHighlighted() {
    return askingCard()
        .flatMap(card -> card.card().getOpenQuestion())
        .flatMap(
            question ->
                buttonForKeys(
                    question == highlightedIn
                        ? highlightedButton
                        : new AnswerButton(question.getSuggestedAnswer())));
  }

  private Optional<CardButton> getButtonForSpace() {
    return askingCard()
        .flatMap(card -> card.card().getOpenQuestion())
        .filter(question -> !question.canLeave())
        .flatMap(question -> buttonForKeys(new AnswerButton(question.getSuggestedAnswer())));
  }

  private Optional<CardButton> buttonForKeys(final @Nullable Object key) {
    return buttonsForKeys().stream().filter(button -> button.key().equals(key)).findFirst();
  }

  private List<CardButton> buttonsForKeys() {
    return askingCard().stream()
        .flatMap(card -> card.buttons().stream())
        .filter(
            button ->
                !(button.key() instanceof ScrollButton || button.key() instanceof OldestButton))
        .toList();
  }

  private Optional<PlacedCard> askingCard() {
    return placed.stream()
        .filter(card -> !card.card().isHeld() && card.card().getOpenQuestion().isPresent())
        .findFirst();
  }

  private Optional<BattleCard> heldCard() {
    return placed.reversed().stream().map(PlacedCard::card).filter(BattleCard::isHeld).findFirst();
  }

  private boolean isPressedByKeys(final CardButton button) {
    return !(button.key() instanceof AnswerButton)
        || ClientSetting.spaceBarConfirmsCasualties.getValueOrThrow()
        || askingCard()
            .flatMap(card -> card.card().getOpenQuestion())
            .flatMap(BattleQuestion::getLosses)
            .isEmpty();
  }

  void keyReleased(final KeyEvent e) {
    keyPresses.released(e);
    keysForCard.remove(e.getKeyCode());
  }

  void focusGained() {
    keyPresses.focusGained();
  }

  void focusLost() {
    keyPresses.focusLost();
    keysForCard.clear();
  }

  private Optional<BattleCard> cardForKeys() {
    return story.getLookedAt().or(this::cardOnMapForKeys).or(story::getPlaying);
  }

  private Optional<BattleCard> cardOnMapForKeys() {
    return cardAt(mouse)
        .filter(card -> !card.card().isBadge())
        .or(
            () ->
                placed.reversed().stream()
                    .filter(c -> c.card().isHeld() && !c.card().isOpenedAgain())
                    .findFirst())
        .or(this::askingCard)
        .or(() -> placed.stream().filter(c -> c.card().isOpenedAgain()).findFirst())
        .map(PlacedCard::card);
  }

  void mouseMoved(final Point point) {
    final Optional<Hint> hint = getHint();
    mouse = point;
    updateHover();
    if (hint.isPresent() || getHint().isPresent()) {
      repaint.run();
    }
  }

  private void updateHover() {
    final Optional<PlacedCard> hovered = cardAt(mouse);
    for (final PlacedCard card : placed) {
      card.card().setHovered(hovered.filter(c -> c == card).isPresent(), clock.getAsLong());
    }
  }

  Point getMouse() {
    return mouse;
  }

  Optional<Hint> getHint() {
    return cardAt(mouse).stream()
        .flatMap(card -> card.hints().stream())
        .filter(hint -> hint.bounds().contains(mouse))
        .findFirst();
  }

  boolean isOnCard(final Point point) {
    return cardAt(point).isPresent();
  }

  private Optional<CardButton> buttonAt(final Point point) {
    return cardAt(point).stream()
        .flatMap(card -> card.buttons().stream())
        .filter(button -> button.bounds().contains(point))
        .findFirst();
  }

  private Optional<PlacedCard> cardAt(final Point point) {
    // last drawn is on top
    return placed.reversed().stream().filter(card -> card.bounds().contains(point)).findFirst();
  }
}
