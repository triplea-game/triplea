package games.strategy.triplea.ui.panels.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.Territory;
import games.strategy.triplea.odds.calculator.BattleOddsOptions;
import games.strategy.triplea.odds.calculator.BattleOddsOptions.LossOrder;
import games.strategy.triplea.odds.calculator.BattleOddsOptions.Option;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.ui.panels.map.BattleOddsCard.Side;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BattleOddsCardDrawerTest extends AbstractClientSettingTestCase {
  private static final BattleOddsOptions OPTIONS =
      new BattleOddsOptions(
          false,
          BattleOddsOptions.NEVER,
          BattleOddsOptions.NEVER,
          false,
          LossOrder.DEFAULT,
          LossOrder.DEFAULT);

  @Test
  void aCollapsedCardHasTheArrowButNoOptionRows() {
    final BattleOddsCardDrawer.PlacedCard card = draw(territory(false), false);

    assertThat(card.optionRows()).isEmpty();
    assertThat(card.bounds().contains(card.expandArrow().getLocation())).isTrue();
  }

  @Test
  void theArrowStaysAtTheEndOfTheDefenderRowOpenOrClosed() {
    final BattleOddsCardDrawer.PlacedCard closed = draw(territory(false), false);
    final BattleOddsCardDrawer.PlacedCard open = draw(territory(false), true);

    assertThat(closed.bounds().contains(closed.expandArrow())).isTrue();
    assertThat(closed.expandArrow().getMaxX()).isGreaterThan(closed.bounds().getMaxX() - 15);
    assertThat(closed.expandArrow().getMaxY()).isGreaterThan(closed.bounds().getMaxY() - 15);
    assertThat(open.expandArrow().getY() - open.bounds().getY())
        .isEqualTo(closed.expandArrow().getY() - closed.bounds().getY());
    assertThat(open.optionRows())
        .allSatisfy(row -> assertThat(row.bounds().intersects(open.expandArrow())).isFalse());
  }

  @Test
  void anExpandedLandCardListsEveryOptionInsideTheCard() {
    final BattleOddsCardDrawer.PlacedCard card = draw(territory(false), true);

    assertThat(card.optionRows())
        .extracting(BattleOddsCardDrawer.OptionRow::option)
        .containsExactly(Option.values());
    assertThat(card.optionRows())
        .allSatisfy(row -> assertThat(card.bounds().contains(row.bounds())).isTrue());
  }

  @Test
  void aCardShowsOnlyTheRowsItsBattleUsesInTheirUsualOrder() {
    final BattleOddsCardDrawer.PlacedCard card =
        draw(
            territory(false),
            true,
            Set.of(
                Option.RETREAT_AFTER_ROUND,
                Option.DEFENDER_LOSS_ORDER,
                Option.ATTACKER_LOSS_ORDER));

    assertThat(card.optionRows())
        .extracting(BattleOddsCardDrawer.OptionRow::option)
        .containsExactly(
            Option.ATTACKER_LOSS_ORDER, Option.DEFENDER_LOSS_ORDER, Option.RETREAT_AFTER_ROUND);
  }

  private static BattleOddsCardDrawer.PlacedCard draw(
      final Territory territory, final boolean expanded) {
    return draw(territory, expanded, EnumSet.allOf(Option.class));
  }

  private static BattleOddsCardDrawer.PlacedCard draw(
      final Territory territory, final boolean expanded, final Set<Option> shownOptions) {
    final BattleOddsCard card =
        new BattleOddsCard(
            territory,
            0.7,
            0.5,
            new Side(6, 3.1),
            new Side(5, 0.9),
            6,
            false,
            OPTIONS,
            shownOptions);
    return BattleOddsCardDrawer.draw(
            new BufferedImage(800, 600, BufferedImage.TYPE_INT_ARGB).createGraphics(),
            List.of(card),
            t -> new Point2D.Double(100, 300),
            t -> new Point(),
            t -> expanded,
            new Dimension(800, 600))
        .getFirst();
  }

  private static Territory territory(final boolean water) {
    final Territory territory = mock(Territory.class);
    when(territory.isWater()).thenReturn(water);
    return territory;
  }
}
