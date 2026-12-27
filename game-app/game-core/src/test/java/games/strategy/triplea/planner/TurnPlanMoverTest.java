package games.strategy.triplea.planner;

import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.triplea.delegate.AbstractDelegateTestCase;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TurnPlanMoverTest extends AbstractDelegateTestCase {
  private IMoveDelegate moveDelegate;
  private TurnPlanMover mover;

  @BeforeEach
  void startCombatMove() {
    final IDelegateBridge bridge = newDelegateBridge(british);
    advanceToStep(bridge, "britishCombatMove");
    moveDelegate = (IMoveDelegate) gameData.getSequence().getStep().getDelegate();
    moveDelegate.setDelegateBridgeAndPlayer(bridge);
    moveDelegate.start();
    mover = new TurnPlanMover(gameData, moveDelegate);
  }

  private Set<UUID> pick(final int count, final UnitType type, final Territory from) {
    return from.getUnits().stream()
        .filter(unit -> unit.getType().equals(type) && unit.isOwnedBy(british))
        .limit(count)
        .map(Unit::getId)
        .collect(Collectors.toSet());
  }

  private static List<String> route(final Territory... territories) {
    return Stream.of(territories).map(Territory::getName).toList();
  }

  private static Set<UUID> unitsIn(final Territory territory) {
    return territory.getUnits().stream().map(Unit::getId).collect(Collectors.toSet());
  }

  @Test
  void makesThisTurnsPartOfALongMove() {
    final Set<UUID> tanks = pick(2, armour, egypt);
    final TurnPlan plan =
        TurnPlan.EMPTY.withMove(tanks, route(egypt, eastAfrica, kenya, southAfrica));

    assertThat(mover.makeMove(plan, plan.moves().getFirst().id())).isEmpty();

    assertThat(unitsIn(kenya)).containsAll(tanks);
    assertThat(mover.getTripsLeft(plan))
        .extracting(trip -> trip.move().route())
        .containsExactly(route(kenya, southAfrica));
  }

  @Test
  void undoingAMoveBringsThePlannedMoveBack() {
    final TurnPlan plan = TurnPlan.EMPTY.withMove(pick(1, armour, egypt), route(egypt, eastAfrica));
    mover.makeAllMoves(plan);
    assertThat(mover.getTripsLeft(plan)).isEmpty();

    moveDelegate.undoMove(0);

    assertThat(mover.getTripsLeft(plan)).extracting(PlannedTrip::move).isEqualTo(plan.moves());
  }

  @Test
  void survivorsMoveWithoutTheUnitsThatWereLost() {
    final Set<UUID> tanks = pick(2, armour, egypt);
    final UUID lost = tanks.iterator().next();
    final TurnPlan plan = TurnPlan.EMPTY.withMove(tanks, route(egypt, eastAfrica));
    gameData.performChange(
        ChangeFactory.removeUnits(egypt, List.of(gameData.getUnits().get(lost))));

    assertThat(mover.makeAllMoves(plan)).isEmpty();

    assertThat(unitsIn(eastAfrica)).containsAnyElementsOf(tanks).doesNotContain(lost);
  }

  @Test
  void aRefusedMoveIsReportedAndTheOthersAreMade() {
    final Set<UUID> tank = pick(1, armour, egypt);
    final Set<UUID> infantryman = pick(1, infantry, eastAfrica);
    final TurnPlan plan =
        TurnPlan.EMPTY
            .withMove(infantryman, route(eastAfrica, southAfrica))
            .withMove(tank, route(egypt, eastAfrica));

    assertThat(mover.makeAllMoves(plan)).containsOnlyKeys(plan.moves().getFirst().id());

    assertThat(unitsIn(eastAfrica)).containsAll(tank).containsAll(infantryman);
  }

  @Test
  void landsTroopsWithThePlannedTransport() {
    final Set<UUID> tank = pick(1, armour, egypt);
    for (final UUID plannedTransport : pick(2, transport, redSea)) {
      final TurnPlan load = TurnPlan.EMPTY.withMove(tank, route(egypt, redSea));
      final Set<UUID> tankAndTransport =
          Stream.concat(tank.stream(), Stream.of(plannedTransport)).collect(Collectors.toSet());
      final TurnPlan sail =
          load.withMoveAfter(
              Set.of(load.moves().getFirst().id()),
              tankAndTransport,
              route(redSea, mozambiqueSeaZone));
      final TurnPlan plan =
          sail.withMoveAfter(
              Set.of(sail.moves().getLast().id()), tank, route(mozambiqueSeaZone, kenya));

      assertThat(mover.makeAllMoves(plan)).isEmpty();

      assertThat(unitsIn(kenya)).containsAll(tank);
      assertThat(unitsIn(mozambiqueSeaZone)).contains(plannedTransport);
      for (int i = moveDelegate.getMovesMade().size() - 1; i >= 0; i--) {
        moveDelegate.undoMove(i);
      }
    }
  }

  @Test
  void aircraftStayForTheFightUntilTheReturnIsAskedFor() {
    final Set<UUID> fighters = pick(1, fighter, egypt);
    final TurnPlan attack = TurnPlan.EMPTY.withMove(fighters, route(egypt, libya, algeria));
    final TurnPlan plan =
        attack.withMoveAfter(
            Set.of(attack.moves().getFirst().id()), fighters, route(algeria, libya, egypt));

    assertThat(mover.makeAllMoves(plan)).isEmpty();
    assertThat(unitsIn(algeria)).containsAll(fighters);

    assertThat(mover.makeMove(plan, plan.moves().getLast().id())).isEmpty();
    assertThat(unitsIn(egypt)).containsAll(fighters);
  }

  @Test
  void aMoveThatThePlayerCallsOffIsNotTriedAgain() {
    final IMoveDelegate callsOff = mock(IMoveDelegate.class);
    when(callsOff.getMovesMade()).thenReturn(List.of());
    when(callsOff.performMove(any())).thenReturn(Optional.empty());
    final TurnPlan plan = TurnPlan.EMPTY.withMove(pick(1, fighter, egypt), route(egypt, congo));

    assertThat(new TurnPlanMover(gameData, callsOff).makeAllMoves(plan)).isEmpty();

    verify(callsOff, times(1)).performMove(any());
  }
}
