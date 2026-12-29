package games.strategy.triplea.ui.panels.map;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.triplea.ui.panels.map.BattleCardSpot.Fight;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.List;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class BattleCardSpotTest {
  private static final Rectangle TERRITORY = new Rectangle(900, 400, 100, 100);
  private static final Point CENTER = new Point(950, 450);
  private static final Dimension SMALL = new Dimension(200, 150);
  private static final Dimension LARGE = new Dimension(300, 500);

  private final BattleCardSpot spot = new BattleCardSpot();

  @Test
  void goesToTheRightWhenNothingIsInTheWay() {
    assertThat(place(SMALL, fight(TERRITORY)).x).isGreaterThan(1000);
  }

  @Test
  void avoidsUnitsLinedUpBesideAFullTerritory() {
    final Fight fight = fight(TERRITORY, unit(1010, 440), unit(1060, 440), unit(1110, 440));

    assertThat(place(SMALL, fight).x).isLessThan(900 - SMALL.width);
  }

  @Test
  void keepsTheLargestSizeOfTheBattleAndGetsLowerWithoutDice() {
    final Dimension view = new Dimension(1200, 900);
    assertThat(spot.keepSize(SMALL, view, true, () -> new Dimension(250, 300)))
        .isEqualTo(new Dimension(250, 300));
    assertThat(spot.keepSize(new Dimension(10, 200), view, true, Dimension::new))
        .isEqualTo(new Dimension(250, 300));

    assertThat(spot.keepSize(SMALL, view, false, Dimension::new))
        .isEqualTo(new Dimension(250, 150));
    assertThat(spot.keepSize(SMALL, new Dimension(800, 600), false, Dimension::new))
        .isEqualTo(SMALL);
  }

  @Test
  void goesBelowWhenUnitsAreOnBothSides() {
    final Fight fight = fight(TERRITORY, unit(1060, 440), unit(800, 440), unit(930, 300));

    assertThat(place(SMALL, fight).y).isGreaterThan(500);
  }

  @ParameterizedTest
  @MethodSource
  void theLowerLeftCornerStaysWhenTheSizeChanges(final Fight fight) {
    final Point small = place(SMALL, fight);
    final Point large = place(LARGE, fight);

    assertThat(large.x).isEqualTo(small.x);
    assertThat(large.y + LARGE.height).isEqualTo(small.y + SMALL.height);
    assertThat(place(SMALL, fight)).isEqualTo(small);
  }

  static List<Fight> theLowerLeftCornerStaysWhenTheSizeChanges() {
    final Rectangle right = unit(1060, 440);
    final Rectangle left = unit(800, 440);
    return List.of(
        fight(TERRITORY),
        fight(TERRITORY, right),
        fight(TERRITORY, right, left, unit(930, 300)),
        fight(TERRITORY, right, left, unit(930, 550)));
  }

  @Test
  void theLowerLeftCornerOfADraggedCardStaysWhenTheSizeChanges() {
    spot.holdAt(new Point(300, 100));
    place(LARGE, fight(TERRITORY));
    spot.letGo();

    assertThat(place(LARGE, fight(TERRITORY))).isEqualTo(new Point(300, 100));
    assertThat(place(SMALL, fight(TERRITORY)))
        .isEqualTo(new Point(300, 100 + LARGE.height - SMALL.height));
  }

  @Test
  void staysOnItsSideWhenUnitsShowUpDuringTheBattle() {
    final Point before = place(SMALL, fight(TERRITORY));

    assertThat(place(SMALL, fight(TERRITORY, unit(1060, 440)))).isEqualTo(before);
  }

  @Test
  void avoidsTheFightWhenNoUnitsAreDrawn() {
    final Rectangle location =
        spot.place(
            SMALL,
            20,
            new Fight(TERRITORY, List.of(), new Point()),
            CENTER,
            card -> new Rectangle(new Point(Math.min(card.x, 850), card.y), card.getSize()));

    assertThat(location.intersects(TERRITORY)).isFalse();
  }

  @Test
  void staysWhereItWasDraggedAndMovesWithTheMap() {
    place(SMALL, fight(TERRITORY));
    spot.holdAt(new Point(650, 470));
    assertThat(place(SMALL, fight(TERRITORY))).isEqualTo(new Point(650, 470));
    assertThat(placeAt(new Point(700, 450)))
        .as("map scrolls under the held card")
        .isEqualTo(new Point(650, 470));

    spot.letGo();
    assertThat(placeAt(new Point(710, 440))).isEqualTo(new Point(660, 460));
  }

  private Point placeAt(final Point anchor) {
    return spot.place(LARGE, 20, fight(TERRITORY), anchor, UnaryOperator.identity()).getLocation();
  }

  @Test
  void lossesDoNotMoveTheCard() {
    final List<Rectangle> before = List.of(new Rectangle(1, 1), new Rectangle(2, 2));
    assertThat(spot.rememberUnits(before)).isEqualTo(before);

    assertThat(spot.rememberUnits(before.subList(0, 1))).isEqualTo(before);
    assertThat(spot.rememberUnits(List.of())).isEqualTo(before);
  }

  private Point place(final Dimension size, final Fight fight) {
    return spot.place(size, 20, fight, CENTER, UnaryOperator.identity()).getLocation();
  }

  private static Fight fight(final Rectangle2D... territoryAndUnits) {
    return new Fight(territoryAndUnits[0], List.of(territoryAndUnits), new Point());
  }

  private static Rectangle unit(final int x, final int y) {
    return new Rectangle(x, y, 40, 40);
  }

  @Test
  void theArrowKeepsItsTargetWhileOtherUnitsAreLost() {
    final Rectangle inTheMiddle = new Rectangle(280, 280, 40, 40);
    final Rectangle lostFirst = new Rectangle(500, 250, 40, 40);
    final Point middle = new Point(310, 310);

    assertThat(MapCardStyle.arrowTarget(List.of(lostFirst, inTheMiddle), middle))
        .isEqualTo(MapCardStyle.arrowTarget(List.of(inTheMiddle), middle))
        .isEqualTo(new Point2D.Double(300, 300));
    assertThat(MapCardStyle.arrowTarget(List.of(), middle)).isEqualTo(middle);
  }
}
