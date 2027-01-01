package games.strategy.triplea.ui.panels.map;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.triplea.ui.panels.map.BattleOddsCardPlacer.Site;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.Shape;
import java.util.List;
import org.junit.jupiter.api.Test;

class BattleOddsCardPlacerTest {
  private static final Dimension CARD = new Dimension(100, 50);
  private static final Rectangle VIEW = new Rectangle(0, 0, 1000, 800);
  private static final Rectangle TERRITORY = new Rectangle(300, 200, 400, 300);
  private static final Rectangle UNITS = new Rectangle(450, 300, 100, 48);

  @Test
  void goesBelowTheUnits() {
    assertThat(place(TERRITORY, List.of(UNITS), List.of(), List.of()))
        .isEqualTo(new Point(450, 352));
  }

  @Test
  void goesToACornerOfTheTerritoryIfThereAreMoreUnitsBelow() {
    final Rectangle unitsInNextTerritory = new Rectangle(480, 380, 48, 48);

    assertThat(place(TERRITORY, List.of(UNITS), List.of(unitsInNextTerritory), List.of()))
        .as("bottom right")
        .isEqualTo(new Point(596, 446));
  }

  @Test
  void leavesOutCornersThatTheTerritoryDoesNotReachInto() {
    // only the upper left half of the box
    final Shape triangle = new Polygon(new int[] {300, 700, 300}, new int[] {200, 200, 500}, 3);
    final Rectangle unitsInNextTerritory = new Rectangle(480, 380, 48, 48);

    assertThat(place(triangle, List.of(UNITS), List.of(unitsInNextTerritory), List.of()))
        .as("top left")
        .isEqualTo(new Point(304, 204));
  }

  @Test
  void leavesOtherCardsReadable() {
    final Rectangle otherCard = new Rectangle(new Point(500, 360), CARD);

    final Point place = place(TERRITORY, List.of(UNITS), List.of(), List.of(otherCard));

    assertThat(new Rectangle(place, CARD).intersects(otherCard)).isFalse();
  }

  @Test
  void hidesNoUnitsAtTheEdgeOfTheView() {
    final Rectangle territory = new Rectangle(400, 700, 200, 100);
    final Rectangle units = new Rectangle(450, 740, 100, 48);

    final Rectangle card =
        new Rectangle(place(territory, List.of(units), List.of(), List.of()), CARD);

    assertThat(card.intersects(units)).isFalse();
    assertThat(VIEW.contains(card)).isTrue();
  }

  @Test
  void hidesAsLittleAsPossibleOnACrowdedMap() {
    final Rectangle everywhereElse = new Rectangle(-1000, -1000, 3000, 3000);
    final Rectangle unitsBelow = new Rectangle(450, 350, 100, 50);

    assertThat(place(TERRITORY, List.of(UNITS), List.of(everywhereElse, unitsBelow), List.of()))
        .isNotEqualTo(new Point(450, 352));
  }

  @Test
  void looksForAFreeSpotFurtherAwayIfUnitsAreAllAround() {
    // a territory too small for the card, with units on all sides, but for a gap at the far right
    final Rectangle territory = new Rectangle(440, 290, 120, 70);
    final List<Rectangle> around =
        List.of(
            new Rectangle(350, 180, 300, 100),
            new Rectangle(350, 370, 300, 100),
            new Rectangle(380, 300, 50, 50),
            new Rectangle(570, 300, 50, 50));

    final Rectangle card = new Rectangle(place(territory, List.of(UNITS), around, List.of()), CARD);

    assertThat(card.intersects(UNITS)).isFalse();
    assertThat(around).noneMatch(card::intersects);
  }

  @Test
  void staysInPlaceWhileTheMapScrolls() {
    final Rectangle unitsInNextTerritory = new Rectangle(480, 340, 48, 48);
    final Rectangle small = new Rectangle(440, 290, 120, 70);
    final Site site =
        new Site(new Point(500, 325), small, List.of(UNITS), List.of(unitsInNextTerritory));

    assertThat(BattleOddsCardPlacer.place(CARD, site, List.of(), new Rectangle(37, 21, 900, 700)))
        .isEqualTo(BattleOddsCardPlacer.place(CARD, site, List.of(), VIEW));
  }

  @Test
  void staysWithATerritoryOutsideTheView() {
    final Rectangle territory = new Rectangle(1200, 200, 200, 200);
    final Rectangle units = new Rectangle(1250, 250, 48, 48);

    assertThat(place(territory, List.of(units), List.of(), List.of()).x).isGreaterThan(VIEW.width);
  }

  @Test
  void goesBelowTheCenterWithoutUnits() {
    assertThat(place(TERRITORY, List.of(), List.of(), List.of())).isEqualTo(new Point(450, 354));
  }

  private static Point place(
      final Shape territory,
      final List<Rectangle> unitsHere,
      final List<Rectangle> otherUnits,
      final List<Rectangle> otherCards) {
    final Rectangle bounds = territory.getBounds();
    final Point center = new Point((int) bounds.getCenterX(), (int) bounds.getCenterY());
    return BattleOddsCardPlacer.place(
        CARD, new Site(center, territory, unitsHere, otherUnits), otherCards, VIEW);
  }
}
