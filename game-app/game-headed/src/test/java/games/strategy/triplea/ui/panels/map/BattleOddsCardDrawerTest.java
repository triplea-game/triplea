package games.strategy.triplea.ui.panels.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import games.strategy.engine.data.Territory;
import games.strategy.triplea.ui.panels.map.BattleOddsCardDrawer.PlacedCard;
import games.strategy.triplea.ui.panels.map.BattleOddsCardPlacer.Site;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BattleOddsCardDrawerTest {
  @Test
  void cardsOfBattlesOnBothSidesOfTheMapEdgeLeaveEachOtherReadable() {
    // a map 5000 wide that repeats, seen from x = 4500 on, so its left edge is at 500 on screen
    final Territory rightOfTheEdge = mock(Territory.class);
    final Territory leftOfTheEdge = mock(Territory.class);
    final Map<Territory, Site> sites =
        Map.of(
            rightOfTheEdge,
            new Site(new Point(20, 300), new Rectangle(0, 200, 150, 200), List.of(), List.of()),
            leftOfTheEdge,
            new Site(
                new Point(4980, 300), new Rectangle(4850, 200, 150, 200), List.of(), List.of()));
    final Map<Territory, Point2D> centersOnScreen =
        Map.of(rightOfTheEdge, new Point(520, 300), leftOfTheEdge, new Point(480, 300));
    final Graphics2D g = new BufferedImage(1000, 800, BufferedImage.TYPE_INT_ARGB).createGraphics();

    final List<PlacedCard> placed =
        BattleOddsCardDrawer.draw(
            g,
            List.of(
                BattleOddsCard.calculating(rightOfTheEdge),
                BattleOddsCard.calculating(leftOfTheEdge)),
            sites::get,
            centersOnScreen::get,
            territory -> new Point(),
            new Dimension(1000, 800));

    assertThat(placed.get(0).bounds().intersects(placed.get(1).bounds()))
        .as("%s covers %s", placed.get(1).bounds(), placed.get(0).bounds())
        .isFalse();
  }
}
