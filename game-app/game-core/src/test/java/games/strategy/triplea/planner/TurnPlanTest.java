package games.strategy.triplea.planner;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class TurnPlanTest {
  private final UUID tank = UUID.randomUUID();
  private final UUID otherTank = UUID.randomUUID();
  private final UUID fighter = UUID.randomUUID();
  private final UUID transport = UUID.randomUUID();

  /** Compares without ids, which are random. */
  private static List<Leg> movesOf(final TurnPlan plan) {
    return plan.moves().stream().map(move -> new Leg(move.units(), move.route())).toList();
  }

  @Nested
  class Planning {
    @Test
    void newMoveFromTheMapReplacesEarlierMovesOfTheUnit() {
      final TurnPlan plan =
          TurnPlan.EMPTY
              .withMove(Set.of(tank, otherTank), List.of("Berlin", "Poland"))
              .withMove(Set.of(tank), List.of("Berlin", "France"));

      assertThat(movesOf(plan))
          .containsExactly(
              new Leg(Set.of(otherTank), List.of("Berlin", "Poland")),
              new Leg(Set.of(tank), List.of("Berlin", "France")));
    }

    @Test
    void moveAfterAnEarlierOneReplacesOnlyWhatFollowed() {
      final TurnPlan attack = TurnPlan.EMPTY.withMove(Set.of(fighter), List.of("Berlin", "Poland"));
      final UUID attackId = attack.moves().getFirst().id();

      final TurnPlan plan =
          attack
              .withMoveAfter(Set.of(attackId), Set.of(fighter), List.of("Poland", "Berlin"))
              .withMoveAfter(Set.of(attackId), Set.of(fighter), List.of("Poland", "Romania"));

      assertThat(movesOf(plan))
          .containsExactly(
              new Leg(Set.of(fighter), List.of("Berlin", "Poland")),
              new Leg(Set.of(fighter), List.of("Poland", "Romania")));
    }

    @Test
    void removingAMoveAlsoRemovesWhatTheUnitsWouldDoAfterIt() {
      final TurnPlan meet =
          TurnPlan.EMPTY
              .withMove(Set.of(tank), List.of("Berlin", "Baltic"))
              .withMove(Set.of(transport), List.of("North Sea", "Baltic"));
      final UUID load = meet.moves().getFirst().id();
      final TurnPlan plan =
          meet.withMoveAfter(
              Set.of(load, meet.moves().getLast().id()),
              Set.of(tank, transport),
              List.of("Baltic", "Gulf"));

      assertThat(movesOf(plan.without(load, Set.of(tank))))
          .containsExactly(
              new Leg(Set.of(transport), List.of("North Sea", "Baltic")),
              new Leg(Set.of(transport), List.of("Baltic", "Gulf")));
    }
  }

  @Nested
  class AfterMoving {
    @Test
    void keepsTheRestOfTheWay() {
      final TurnPlan plan =
          TurnPlan.EMPTY.withMove(Set.of(tank), List.of("Berlin", "Poland", "Russia"));

      final TurnPlan left =
          plan.afterMoving(List.of(new Leg(Set.of(tank), List.of("Berlin", "Poland"))));

      assertThat(left.moves())
          .containsExactly(
              new PlannedMove(
                  plan.moves().getFirst().id(), Set.of(tank), List.of("Poland", "Russia")));
    }

    @Test
    void unitsLeftBehindKeepTheWholeWay() {
      final TurnPlan plan =
          TurnPlan.EMPTY.withMove(Set.of(tank, otherTank), List.of("Berlin", "Poland", "Russia"));

      final TurnPlan left =
          plan.afterMoving(List.of(new Leg(Set.of(tank), List.of("Berlin", "Poland"))));

      assertThat(movesOf(left))
          .containsExactly(
              new Leg(Set.of(otherTank), List.of("Berlin", "Poland", "Russia")),
              new Leg(Set.of(tank), List.of("Poland", "Russia")));
    }

    @Test
    void roundTripIsDoneInOrder() {
      final TurnPlan attack = TurnPlan.EMPTY.withMove(Set.of(fighter), List.of("Berlin", "Poland"));
      final TurnPlan plan =
          attack.withMoveAfter(
              Set.of(attack.moves().getFirst().id()), Set.of(fighter), List.of("Poland", "Berlin"));
      final Leg out = new Leg(Set.of(fighter), List.of("Berlin", "Poland"));
      final Leg back = new Leg(Set.of(fighter), List.of("Poland", "Berlin"));

      assertThat(movesOf(plan.afterMoving(List.of(out)))).containsExactly(back);
      assertThat(plan.afterMoving(List.of(out, back)).isEmpty()).isTrue();
    }

    @Test
    void otherMovesChangeNothing() {
      final TurnPlan plan = TurnPlan.EMPTY.withMove(Set.of(tank), List.of("Berlin", "Poland"));

      final TurnPlan left =
          plan.afterMoving(
              List.of(
                  new Leg(Set.of(tank), List.of("Berlin", "France")),
                  new Leg(Set.of(otherTank), List.of("Berlin", "Poland"))));

      assertThat(left).isEqualTo(plan);
    }
  }

  @Nested
  class KeepReachable {
    @Test
    void dropsLostUnitsAndUnitsThatWentElsewhere() {
      final TurnPlan plan =
          TurnPlan.EMPTY.withMove(
              Set.of(tank, otherTank, fighter), List.of("Berlin", "Poland", "Russia"));

      final TurnPlan left = plan.keepReachable(Map.of(tank, "Berlin", otherTank, "France"));

      assertThat(movesOf(left))
          .containsExactly(new Leg(Set.of(tank), List.of("Berlin", "Poland", "Russia")));
    }

    @Test
    void keepsMovesThatStartWhereAnEarlierOneEnds() {
      final TurnPlan attack = TurnPlan.EMPTY.withMove(Set.of(fighter), List.of("Berlin", "Poland"));
      final TurnPlan plan =
          attack.withMoveAfter(
              Set.of(attack.moves().getFirst().id()), Set.of(fighter), List.of("Poland", "Berlin"));

      assertThat(plan.keepReachable(Map.of(fighter, "Berlin"))).isEqualTo(plan);
      assertThat(plan.keepReachable(Map.of(fighter, "France")).isEmpty()).isTrue();
    }
  }
}
