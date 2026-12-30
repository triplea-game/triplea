package games.strategy.triplea.ui.panels.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import games.strategy.engine.data.Territory;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.Die;
import games.strategy.triplea.delegate.Die.DieType;
import games.strategy.triplea.delegate.battle.BattleState.Side;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class BattleStoryTest extends AbstractClientSettingTestCase {
  private static final long NOW = 60_000;

  private final List<Territory> shownOnMap = new ArrayList<>();
  private final BattleStory story = new BattleStory(shownOnMap::add);
  private int skipped;
  private BattleCard first;
  private BattleCard second;
  private BattleCard playing;

  @BeforeEach
  void setUp() {
    first = watchedCard(2);
    second = watchedCard(3);
    playing = watchedCard(2);
    finish(first);
    finish(second);
    story.setCards(List.of(first, second, playing));
  }

  @Test
  void theArrowsStayInTheBattle() {
    for (int i = 0; i < 5; i++) {
      story.stepBack(playing, NOW);
      story.stepBackRound(playing, NOW);
    }
    assertThat(playing.isAtOpening()).isTrue();
    assertThat(playing.canGoBack()).isFalse();
    assertThat(story.getLookedAt()).isEmpty();

    story.open(first, NOW);
    for (int i = 0; i < 5; i++) {
      story.stepForward(first, NOW);
      story.stepForwardRound(first, NOW);
    }
    assertThat(story.getLookedAt()).contains(first);
    assertThat(first.canGoForward()).isFalse();
    assertThat(shownOnMap).isEmpty();
  }

  @Test
  void oddsOfABattleBetweenOthersAreOnlyWorkedOutForALookAtItsOpening() {
    final AtomicInteger calculations = new AtomicInteger();
    first.setOpeningOdds(new OpeningOdds(result -> calculations.incrementAndGet()), Side.OFFENSE);

    story.open(first, NOW);
    story.stepBack(first, NOW);
    assertThat(calculations).hasValue(0);

    story.stepBack(first, NOW);
    assertThat(calculations).hasValue(1);
    story.stepForward(first, NOW);
    story.stepBack(first, NOW);
    assertThat(calculations).as("kept").hasValue(1);
  }

  @Test
  void oldestGoesToTheStartOfTheSameBattle() {
    story.goToOldest(playing, NOW);
    assertThat(playing.isAtOpening()).isTrue();

    story.open(second, NOW);
    story.goToOldest(second, NOW);
    assertThat(second.isAtOpening()).isTrue();
    assertThat(story.getLookedAt()).contains(second);
  }

  @Test
  void otherBattlesOpenAtTheirStart() {
    story.goToBattleBefore(playing, NOW);
    assertThat(story.getLookedAt()).contains(second);
    assertThat(second.isAtOpening()).isTrue();
    story.goToBattleBefore(second, NOW);
    story.goToBattleBefore(first, NOW);
    assertThat(story.getLookedAt()).as("none before the first").contains(first);

    story.goToBattleAfter(first, NOW);
    story.goToBattleAfter(second, NOW);
    story.goToBattleAfter(playing, NOW);
    assertThat(playing.isAtOpening()).isTrue();
    assertThat(second.isBadge()).isTrue();
  }

  @Test
  void steppingAcrossBattlesPassesEveryStepOfEach() {
    story.goToBattleBefore(second, NOW);
    assertThat(first.isAtOpening()).isTrue();
    for (int i = 0; i < 2; i++) {
      story.stepForwardAcrossBattles(first, NOW);
      assertThat(story.getLookedAt()).contains(first);
    }

    while (first.canGoForward()) {
      story.stepForwardAcrossBattles(first, NOW);
    }
    assertThat(story.getLookedAt()).as("its end is a step too").contains(first);
    story.stepForwardAcrossBattles(first, NOW);
    assertThat(story.getLookedAt()).contains(second);
    assertThat(second.isAtOpening()).isTrue();
    assertThat(first.isBadge()).isTrue();

    story.stepBackAcrossBattles(second, NOW);
    assertThat(story.getLookedAt()).contains(first);
    assertThat(first.isHeld()).as("how it ended").isFalse();
    assertThat(second.isBadge()).isTrue();
  }

  @Test
  void steppingAcrossBattlesStopsAtTheFirstAndAtTheOneBeingFought() {
    story.goToBattleBefore(second, NOW);
    story.stepBackAcrossBattles(first, NOW);
    assertThat(story.getLookedAt()).contains(first);
    assertThat(first.isAtOpening()).isTrue();

    story.goToBattleAfter(second, NOW);
    for (int i = 0; i < 5; i++) {
      story.stepForwardAcrossBattles(playing, NOW);
    }
    assertThat(playing.isHeld()).isFalse();
    assertThat(story.getLookedAt()).isEmpty();
  }

  @Test
  void aListedBattleOpensWhereItWasFought() {
    story.openOnMap(first, NOW);

    assertThat(story.getLookedAt()).contains(first);
    assertThat(shownOnMap).containsExactly(first.getTerritory());
  }

  @Test
  void openingABattleFoldsTheOneThatWasOpen() {
    story.open(first, NOW);
    story.open(second, NOW);

    assertThat(first.isBadge()).isTrue();
    assertThat(second.isOpenedAgain()).isTrue();
  }

  @Test
  void newestLeavesTheBattleOpenThoughAnotherOneIsFought() {
    story.open(first, NOW);
    story.goToOldest(first, NOW);

    first.goToNewest(NOW);

    assertThat(story.getLookedAt()).contains(first);
    assertThat(first.isHeld()).isFalse();
    assertThat(shownOnMap).isEmpty();
  }

  @Test
  void theLastBattleCanBeLeftWhenAllAreOver() {
    finish(playing);
    story.open(playing, NOW);

    story.skip(playing, NOW);

    assertThat(playing.isBadge()).isTrue();
    assertThat(shownOnMap).isEmpty();
  }

  @Test
  void skippingReturnsToTheBattleThatPlaysBeforeItEndsIt() {
    story.open(first, NOW);

    story.skip(first, NOW);
    assertThat(story.getLookedAt()).isEmpty();
    assertThat(shownOnMap).containsExactly(playing.getTerritory());
    story.stepBack(playing, NOW);
    story.skip(playing, NOW);
    assertThat(playing.isHeld()).isFalse();
    assertThat(skipped).as("only back at its newest roll").isZero();
    story.skip(playing, NOW);
    assertThat(skipped).isOne();
  }

  @Test
  void ofSeveralBattlesInATerritoryOnlyTheNewestHasABadge() {
    final BattleCard later = watchedCard(1, first.getTerritory());
    finish(later);
    final List<BattleCard> cards = List.of(first, second, later);
    assertThat(cards)
        .filteredOn(card -> MapPanel.isNewestInItsTerritory(card, cards))
        .containsExactly(second, later);

    story.open(first, NOW);

    assertThat(cards)
        .as("the badge would lie under the open card")
        .filteredOn(card -> MapPanel.isNewestInItsTerritory(card, cards))
        .containsExactly(first, second);
  }

  private BattleCard watchedCard(final int rolls) {
    return watchedCard(rolls, mock(Territory.class));
  }

  private BattleCard watchedCard(final int rolls, final Territory territory) {
    final BattleCard card =
        new BattleCard(
            territory,
            "Germans",
            "Russians",
            List.of(),
            List.of(),
            Map.of(),
            false,
            (side, units) -> 0);
    card.keep();
    card.watch(() -> skipped++);
    for (int i = 0; i < rolls; i++) {
      card.roll(
          Side.OFFENSE,
          null,
          new DiceRoll(List.of(new Die(5, 1, DieType.MISS)), 0, 0, "Germans"),
          0);
    }
    return card;
  }

  private static void finish(final BattleCard card) {
    card.end("Germans win", 0);
    card.advance(NOW);
    assertThat(card.isBadge()).isTrue();
  }
}
