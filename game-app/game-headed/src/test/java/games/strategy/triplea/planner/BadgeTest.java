package games.strategy.triplea.planner;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.triplea.planner.Badge.Button;
import games.strategy.triplea.planner.Badge.Hit;
import games.strategy.triplea.planner.PlannedTrip.Stop;
import java.awt.Point;
import java.awt.geom.Point2D;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BadgeTest {
  private static final double HALF_SIZE_MAP = 0.5;

  private static PlannedTrip trip(final List<String> route, final Stop... stops) {
    return new PlannedTrip(
        new PlannedMove(UUID.randomUUID(), Set.of(UUID.randomUUID()), route),
        List.of(stops),
        Set.of());
  }

  private static List<Badge> placeBadges(final PlannedTrip... trips) {
    return Badge.placeBadges(
        List.of(trips), territory -> new Point(territory.charAt(0) * 100, 0), HALF_SIZE_MAP);
  }

  private static Point2D rightOf(final Badge badge, final double pixelsOnScreen) {
    return new Point2D.Double(
        badge.position().getX() + pixelsOnScreen / HALF_SIZE_MAP, badge.position().getY());
  }

  @Test
  void eachTurnOfATripHasItsNumber() {
    final List<Badge> badges =
        placeBadges(trip(List.of("A", "B", "C", "D"), new Stop(2, 1), new Stop(3, 2)));

    assertThat(badges).extracting(Badge::turn).containsExactly(Optional.of(1), Optional.of(2));
    assertThat(badges).extracting(Badge::isEnd).containsExactly(false, true);
  }

  @Test
  void anEndThatCannotBeReachedHasABadgeWithoutATurn() {
    assertThat(placeBadges(trip(List.of("A", "B", "C"), new Stop(1, 1))))
        .extracting(Badge::turn)
        .containsExactly(Optional.of(1), Optional.empty());
  }

  @Test
  void badgesInTheSameTerritoryDoNotOverlapOnTheScreen() {
    final List<Badge> badges =
        placeBadges(
            trip(List.of("A", "C"), new Stop(1, 1)), trip(List.of("B", "C"), new Stop(1, 1)));

    assertThat(badges.getFirst().position().distance(badges.getLast().position()) * HALF_SIZE_MAP)
        .isGreaterThanOrEqualTo(Badge.SIZE);
  }

  @Test
  void theOtherButtonsAreThereOnlyWhileTheMouseIsOnTheBadge() {
    final List<Badge> badges = placeBadges(trip(List.of("A", "B"), new Stop(1, 1)));
    final Badge badge = badges.getFirst();
    final Point2D removeButton = rightOf(badge, 2 * Badge.SIZE);

    assertThat(Badge.findHit(badges, Optional.empty(), removeButton, HALF_SIZE_MAP)).isEmpty();
    assertThat(Badge.findHit(badges, Optional.of(badge), removeButton, HALF_SIZE_MAP))
        .contains(new Hit(badge, Button.REMOVE));
    assertThat(Badge.findHit(badges, Optional.empty(), rightOf(badge, 0), HALF_SIZE_MAP))
        .contains(new Hit(badge, Button.NUMBER));
  }

  @Test
  void aStopOnTheWayTakesNoClicks() {
    final List<Badge> badges =
        placeBadges(trip(List.of("A", "B", "C"), new Stop(1, 1), new Stop(2, 2)));

    assertThat(
            Badge.findHit(badges, Optional.empty(), rightOf(badges.getFirst(), 0), HALF_SIZE_MAP))
        .isEmpty();
  }
}
