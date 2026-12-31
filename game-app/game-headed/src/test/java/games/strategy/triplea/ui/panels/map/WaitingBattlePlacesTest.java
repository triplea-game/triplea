package games.strategy.triplea.ui.panels.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import games.strategy.engine.data.Territory;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class WaitingBattlePlacesTest {
  private static final Dimension MAP = new Dimension(3000, 2000);
  private static final Dimension CARD = new Dimension(200, 110);

  private final WaitingBattlePlaces places = new WaitingBattlePlaces();

  @Test
  void cardsOfNeighboursCoverNeitherEachOtherNorTheUnits() {
    final List<WaitingBattlePlaces.Fight> fights =
        List.of(fight(1000, 800), fight(1120, 830), fight(1060, 930), fight(1200, 900));

    final List<Rectangle> cards = List.copyOf(places.of(fights, 1, MAP).values());

    IntStream.range(0, cards.size())
        .forEach(
            i -> {
              assertThat(cards.subList(i + 1, cards.size())).noneMatch(cards.get(i)::intersects);
              assertThat(fights).noneMatch(fight -> cards.get(i).intersects(fight.units().get(0)));
            });
  }

  @Test
  void theOthersStayWhenABattleIsOver() {
    final WaitingBattlePlaces.Fight one = fight(1000, 800);
    final WaitingBattlePlaces.Fight other = fight(1100, 820);
    final Map<Territory, Rectangle> before = Map.copyOf(places.of(List.of(one, other), 1, MAP));

    assertThat(places.of(List.of(other), 1, MAP))
        .containsExactly(Map.entry(other.territory(), before.get(other.territory())));
  }

  @Test
  void aCardThatGetsNarrowerMovesNoCards() {
    final WaitingBattlePlaces.Fight one = fight(1000, 800);
    final WaitingBattlePlaces.Fight other = fight(1100, 820);
    final Map<Territory, Rectangle> before = Map.copyOf(places.of(List.of(one, other), 1, MAP));
    final var narrower =
        new WaitingBattlePlaces.Fight(one.territory(), new Dimension(150, 110), one.units());

    final Map<Territory, Rectangle> after = places.of(List.of(narrower, other), 1, MAP);

    assertThat(after.get(other.territory())).isEqualTo(before.get(other.territory()));
    assertThat(after.get(one.territory()).getLocation())
        .isEqualTo(before.get(one.territory()).getLocation());
    assertThat(after.get(one.territory()).width).isEqualTo(150);
  }

  @Test
  void aCardAtTheCornerStaysOnTheMap() {
    final WaitingBattlePlaces.Fight corner = fight(5, 5);

    assertThat(
            new Rectangle(MAP).contains(places.of(List.of(corner), 1, MAP).get(corner.territory())))
        .isTrue();
  }

  private static WaitingBattlePlaces.Fight fight(final int x, final int y) {
    return new WaitingBattlePlaces.Fight(
        mock(Territory.class), CARD, List.of(new Rectangle(x, y, 60, 40)));
  }
}
