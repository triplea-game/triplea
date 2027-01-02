package games.strategy.triplea.planner;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.triplea.planner.MoveAdder.Travellers;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MoveAdderTest {
  private static final UUID TANK = UUID.randomUUID();
  private static final UUID SHIP = UUID.randomUUID();
  private static final UUID FIGHTER = UUID.randomUUID();

  private static boolean isWater(final String territory) {
    return territory.startsWith("sea");
  }

  @ParameterizedTest
  @CsvSource({
    "A B C,             A B C",
    "sea1 sea2,         sea1 sea2",
    "A sea1,            A sea1",
    "sea1 A,            sea1 A",
    "A sea1 B,          A sea1|sea1 B",
    "A B sea1 sea2 C D, A B|B sea1|sea1 sea2|sea2 C|C D"
  })
  void splitsARouteWhereLandMeetsWater(final String route, final String parts) {
    assertThat(MoveAdder.splitAtCoasts(List.of(route.split(" ")), MoveAdderTest::isWater))
        .extracting(part -> String.join(" ", part))
        .containsExactly(parts.split("[|]"));
  }

  @Test
  void theTransportJoinsTheTroopsOnlyWhereTheySail() {
    final TurnPlan plan =
        MoveAdder.addMoves(
            TurnPlan.EMPTY,
            Set.of(),
            new Travellers(Set.of(TANK), Set.of(SHIP), Set.of()),
            List.of("A", "sea1", "sea2", "B"),
            MoveAdderTest::isWater);

    assertThat(plan.moves())
        .extracting(PlannedMove::units)
        .containsExactly(Set.of(TANK), Set.of(TANK, SHIP), Set.of(TANK));
  }

  @Test
  void aircraftFlyTheWholeWayInOneMove() {
    final List<String> route = List.of("A", "sea1", "B");

    final TurnPlan plan =
        MoveAdder.addMoves(
            TurnPlan.EMPTY,
            Set.of(),
            new Travellers(Set.of(TANK), Set.of(), Set.of(FIGHTER)),
            route,
            MoveAdderTest::isWater);

    assertThat(plan.moves())
        .filteredOn(move -> move.units().contains(FIGHTER))
        .extracting(PlannedMove::route)
        .containsExactly(route);
  }
}
