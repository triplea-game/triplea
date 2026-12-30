package games.strategy.triplea.ui.panels.map;

import games.strategy.engine.data.Territory;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Consumer;
import java.util.stream.IntStream;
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

  /** Goes on to the end of the battle before at the start of this one. */
  void stepBackAcrossBattles(final BattleCard card, final long now) {
    final int before = cards.indexOf(card) - 1;
    if (card.canGoBack()) {
      stepBack(card, now);
    } else if (before >= 0) {
      openAtEnd(cards.get(before), now);
    }
  }

  /** Goes on to the start of the battle after at the end of this one. */
  void stepForwardAcrossBattles(final BattleCard card, final long now) {
    if (card.canGoForward()) {
      stepForward(card, now);
    } else if (card.isOver()) {
      goToBattleAfter(card, now);
    }
  }

  private void openAtEnd(final BattleCard card, final long now) {
    open(card, now);
    card.goToNewest(now);
    showOnMap.accept(card.getTerritory());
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

  void goToBattleBefore(final BattleCard card, final long now) {
    goToOtherBattle(cards.indexOf(card) - 1, now);
  }

  void goToBattleAfter(final BattleCard card, final long now) {
    goToOtherBattle(cards.indexOf(card) + 1, now);
  }

  /** Whether there was one, which then opens where it was fought. */
  boolean goToLatestFinished(final long now) {
    final OptionalInt latest =
        IntStream.range(0, cards.size()).filter(i -> cards.get(i).isBadge()).max();
    latest.ifPresent(index -> goToOtherBattle(index, now));
    return latest.isPresent();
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

  /** The battles between others wait while one is open. */
  private void closeAndGoOn(final BattleCard card, final long now) {
    leaveOthers(null, now);
    if (isBattleGoingOn() && cards.getLast() != card) {
      showOnMap.accept(cards.getLast().getTerritory());
    }
  }

  /** Finishes a battle that plays by itself at once, or returns to the present. */
  void skip(final BattleCard card, final long now) {
    if (card.isOpenedAgain()) {
      closeAndGoOn(card, now);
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
