package games.strategy.triplea.ui.panels.map;

import games.strategy.engine.data.Territory;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import lombok.RequiredArgsConstructor;

/**
 * Steps through the rolls of a battle on the map, and goes from one that is over to the present. At
 * most one finished battle is open at a time. Only used on the event dispatch thread.
 */
@RequiredArgsConstructor
final class BattleStory {
  private final Consumer<Territory> showOnMap;
  private List<BattleCard> cards = List.of();
  private @Nullable BattleCard steppedTo;

  /** In the order in which they were fought. */
  void setCards(final List<BattleCard> cards) {
    this.cards = List.copyOf(cards);
    final boolean goingOn = isBattleGoingOn();
    for (final BattleCard card : cards) {
      card.setOtherBattleGoingOn(goingOn && card != cards.getLast());
    }
  }

  /** The battle that the player went back to, or opened again. */
  Optional<BattleCard> getLookedAt() {
    return Optional.ofNullable(steppedTo).filter(BattleCard::isOpenedAgain).filter(cards::contains);
  }

  /** The battle between others that plays by itself. */
  Optional<BattleCard> getPlaying() {
    return cards.stream()
        .skip(Math.max(0, cards.size() - 1))
        .filter(card -> card.isWatched() && !card.isBadge() && !card.isOpenedAgain())
        .findFirst();
  }

  void open(final BattleCard card, final long now) {
    leaveOthers(card, now);
    card.openAgain();
    steppedTo = card;
  }

  void openOnMap(final BattleCard card, final long now) {
    if (card.isBadge() && cards.contains(card)) {
      open(card, now);
      showOnMap.accept(card.getTerritory());
    }
  }

  void stepBack(final BattleCard card, final long now) {
    if (card.canGoBack()) {
      card.goBack(now);
      steppedTo = card;
    }
  }

  void stepBackRound(final BattleCard card, final long now) {
    if (card.canGoBack()) {
      card.goBackRound(now);
      steppedTo = card;
    }
  }

  void stepForward(final BattleCard card, final long now) {
    if (card.canGoForward()) {
      card.goForward(now);
    }
  }

  void stepForwardRound(final BattleCard card, final long now) {
    if (card.canGoForward()) {
      card.goForwardRound(now);
    }
  }

  private void openAtOpening(final BattleCard card, final long now) {
    leaveOthers(card, now);
    if (card.isBadge()) {
      card.openAgainAtOpening();
    } else {
      card.goToOpening(now);
    }
    steppedTo = card;
  }

  boolean hasSeveralBattles() {
    return cards.size() > 1;
  }

  void goToBattleBefore(final BattleCard card, final long now) {
    goToOtherBattle(cards.indexOf(card) - 1, now);
  }

  void goToBattleAfter(final BattleCard card, final long now) {
    goToOtherBattle(cards.indexOf(card) + 1, now);
  }

  private void goToOtherBattle(final int index, final long now) {
    if (index >= 0 && index < cards.size()) {
      openAtOpening(cards.get(index), now);
      showOnMap.accept(cards.get(index).getTerritory());
    }
  }

  /** To where this battle began. */
  void goToOldest(final BattleCard card, final long now) {
    if (card.canGoBack()) {
      openAtOpening(card, now);
    }
  }

  /** Back to the battle that is being fought, or else to how this one ended. */
  void goToNewest(final BattleCard card, final long now) {
    if (!card.isOpenedAgain() || !(card.isWatched() || isBattleGoingOn())) {
      card.goToNewest(now);
      return;
    }
    leaveOthers(null, now);
    if (isBattleGoingOn() && cards.getLast() != card) {
      showOnMap.accept(cards.getLast().getTerritory());
    }
  }

  /** Finishes a battle that plays by itself at once, or returns to the present. */
  void skip(final BattleCard card, final long now) {
    if (card.isOpenedAgain() || card.isHeld()) {
      goToNewest(card, now);
    } else {
      card.skip();
    }
  }

  private boolean isBattleGoingOn() {
    return !cards.isEmpty() && !cards.getLast().isOver();
  }

  private void leaveOthers(final @Nullable BattleCard card, final long now) {
    cards.stream()
        .filter(other -> other != card)
        .forEach(
            other -> {
              if (other.isOpenedAgain()) {
                other.close();
              } else if (!other.isBadge()) {
                other.goToNewest(now);
              }
            });
  }
}
