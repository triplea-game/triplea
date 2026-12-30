package games.strategy.triplea.ui.panels.map;

import games.strategy.engine.data.Territory;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import lombok.RequiredArgsConstructor;

/**
 * Steps through the rolls of all battles on the map, from one card to the next. At most one
 * finished battle is open at a time. Only used on the event dispatch thread.
 */
@RequiredArgsConstructor
final class BattleStory {
  private final Consumer<Territory> showOnMap;
  private List<BattleCard> cards = List.of();
  private @Nullable BattleCard steppedTo;

  /** In the order in which they were fought. */
  void setCards(final List<BattleCard> cards) {
    this.cards = List.copyOf(cards);
    for (int i = 0; i < cards.size(); i++) {
      cards.get(i).setBattleBefore(i > 0);
      cards.get(i).setBattleAfter(i < cards.size() - 1);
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
    } else {
      stepToBattleBefore(card, now);
    }
  }

  void stepBackRound(final BattleCard card, final long now) {
    if (card.canGoBack()) {
      card.goBackRound(now);
      steppedTo = card;
    } else {
      stepToBattleBefore(card, now);
    }
  }

  private void stepToBattleBefore(final BattleCard card, final long now) {
    final int index = cards.indexOf(card);
    if (index > 0) {
      open(cards.get(index - 1), now);
      showOnMap.accept(steppedTo.getTerritory());
    }
  }

  void stepForward(final BattleCard card, final long now) {
    if (card.canGoForward()) {
      card.goForward(now);
    } else if (card.isOpenedAgain()) {
      stepToBattleAfter(card, now);
    }
  }

  void stepForwardRound(final BattleCard card, final long now) {
    if (card.canGoForward()) {
      card.goForwardRound(now);
    } else if (card.isOpenedAgain()) {
      stepToBattleAfter(card, now);
    }
  }

  private void stepToBattleAfter(final BattleCard card, final long now) {
    final int next = cards.indexOf(card) + 1;
    if (next == cards.size()) {
      goToNewest(card, now);
      return;
    }
    openAtOpening(cards.get(next), now);
    showOnMap.accept(steppedTo.getTerritory());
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
    final BattleCard last = cards.isEmpty() ? card : cards.getLast();
    if (last != card) {
      showOnMap.accept(last.getTerritory());
    }
  }

  /** To the next battle, which finishes this one at once if it is still being fought. */
  void skip(final BattleCard card, final long now) {
    if (card.isOpenedAgain()) {
      stepToBattleAfter(card, now);
    } else if (card.isHeld()) {
      card.goToNewest(now);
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
