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
  void leftGoesThroughEveryRollAndOnToTheBattlesBefore() {
    story.stepBack(playing, NOW);
    assertThat(playing.isHeld()).isTrue();
    story.stepBack(playing, NOW);
    assertThat(playing.isAtOpening()).isTrue();

    story.stepBack(playing, NOW);
    assertThat(playing.isHeld()).as("follows its battle again").isFalse();
    assertThat(story.getLookedAt()).contains(second);
    assertThat(shownOnMap).containsExactly(second.getTerritory());

    for (int step = 0; step < 4; step++) {
      assertThat(story.getLookedAt()).contains(second);
      story.stepBack(second, NOW);
    }
    assertThat(second.isBadge()).isTrue();
    assertThat(story.getLookedAt()).contains(first);
  }

  @Test
  void leftStopsBeforeTheFirstRollOfTheFirstBattle() {
    story.open(first, NOW);

    for (int i = 0; i < 5; i++) {
      story.stepBack(first, NOW);
    }

    assertThat(story.getLookedAt()).contains(first);
    assertThat(first.isAtOpening()).isTrue();
    assertThat(first.canStepBack()).isFalse();
  }

  @Test
  void rightReturnsToTheOpeningOfTheBattleThatPlays() {
    story.open(second, NOW);
    story.stepForward(second, NOW);
    assertThat(second.isHeld()).as("shows how it ended").isFalse();

    story.stepForward(second, NOW);

    assertThat(second.isBadge()).isTrue();
    assertThat(playing.isAtOpening()).isTrue();
    story.stepForward(playing, NOW);
    assertThat(playing.isHeld()).isTrue();
    assertThat(playing.shownRoll()).isPresent();
    story.stepForward(playing, NOW);
    assertThat(playing.isHeld()).isFalse();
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

    story.stepBack(second, NOW);
    assertThat(story.getLookedAt()).as("left goes on from there").contains(first);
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
  void newestLeavesTheEarlierBattle() {
    story.open(first, NOW);

    story.goToNewest(first, NOW);

    assertThat(story.getLookedAt()).isEmpty();
    assertThat(shownOnMap).containsExactly(playing.getTerritory());
  }

  @Test
  void theLastBattleCanBeLeftWhenAllAreOver() {
    finish(playing);
    story.open(playing, NOW);
    story.stepForward(playing, NOW);

    story.stepForward(playing, NOW);

    assertThat(playing.isBadge()).isTrue();
  }

  @Test
  void skippingGoesToTheNextBattleAndEndsTheOneThatPlays() {
    story.open(first, NOW);

    story.skip(first, NOW);
    assertThat(story.getLookedAt()).contains(second);
    story.skip(second, NOW);
    assertThat(skipped).as("still looking back").isZero();
    story.skip(playing, NOW);
    assertThat(skipped).as("back at its newest roll").isZero();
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
