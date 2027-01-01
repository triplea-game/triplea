package games.strategy.triplea.planner;

import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.google.common.collect.Sets;
import games.strategy.engine.data.Change;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameDataUtils;
import games.strategy.triplea.Constants;
import games.strategy.triplea.delegate.AbstractDelegateTestCase;
import games.strategy.triplea.delegate.GameDataTestUtil;
import games.strategy.triplea.delegate.MoveDelegate;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.planner.PlannedTrip.Stop;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TurnPlanMoverTest extends AbstractDelegateTestCase {
  private MoveDelegate moveDelegate;
  private TurnPlanMover mover;

  @BeforeEach
  void startCombatMove() {
    start("britishCombatMove");
  }

  private void start(final String step) {
    final IDelegateBridge bridge = newDelegateBridge(british);
    advanceToStep(bridge, step);
    moveDelegate = (MoveDelegate) gameData.getSequence().getStep().getDelegate();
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

  private List<PlannedTrip> getTripsLeft(final TurnPlan plan) {
    return TurnPlanMover.getTripsLeft(
        gameData, plan, TurnPlanMover.toLegs(moveDelegate.getMovesMade()));
  }

  @Test
  void makesThisTurnsPartOfALongMove() {
    final Set<UUID> tanks = pick(2, armour, egypt);
    final TurnPlan plan =
        TurnPlan.EMPTY.withMove(tanks, route(egypt, eastAfrica, kenya, southAfrica));

    assertThat(mover.makeMove(plan, plan.moves().getFirst().id())).isEmpty();

    assertThat(unitsIn(kenya)).containsAll(tanks);
    assertThat(getTripsLeft(plan))
        .extracting(trip -> trip.move().route())
        .containsExactly(route(kenya, southAfrica));
  }

  @Test
  void undoingAMoveBringsThePlannedMoveBack() {
    final TurnPlan plan = TurnPlan.EMPTY.withMove(pick(1, armour, egypt), route(egypt, eastAfrica));
    mover.makeAllMoves(plan);
    assertThat(getTripsLeft(plan)).isEmpty();

    moveDelegate.undoMove(0);

    assertThat(getTripsLeft(plan)).extracting(PlannedTrip::move).isEqualTo(plan.moves());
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

    assertThat(mover.makeAllMoves(plan)).containsOnlyKeys(plan.moves().getFirst());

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
  void landsInfantryThatSailedInTheSameTurn() {
    final Set<UUID> infantryman = add(1, infantry, egypt);
    final Set<UUID> ship = pick(1, transport, redSea);
    final TurnPlan load = TurnPlan.EMPTY.withMove(infantryman, route(egypt, redSea));
    final TurnPlan sail =
        load.withMoveAfter(
            Set.of(load.moves().getFirst().id()),
            union(infantryman, ship),
            route(redSea, mozambiqueSeaZone));
    final TurnPlan plan =
        sail.withMoveAfter(
            Set.of(sail.moves().getLast().id()), infantryman, route(mozambiqueSeaZone, kenya));

    assertThat(mover.makeAllMoves(plan)).isEmpty();

    assertThat(unitsIn(kenya)).containsAll(infantryman);
  }

  @Test
  void infantryWithBonusMovementWaitsAtTheCoastUntilNextTurn() {
    final Unit infantryman = infantry.create(1, british).getFirst();
    gameData.performChange(ChangeFactory.addUnits(eastAfrica, List.of(infantryman)));
    gameData.performChange(
        ChangeFactory.unitPropertyChange(infantryman, 1, Unit.PropertyName.BONUS_MOVEMENT));
    final TurnPlan plan =
        TurnPlan.EMPTY.withMove(Set.of(infantryman.getId()), route(eastAfrica, egypt, redSea));

    assertThat(mover.makeAllMoves(plan)).isEmpty();

    assertThat(unitsIn(egypt)).contains(infantryman.getId());
    assertThat(getTripsLeft(plan).getFirst().legThisTurn()).isEmpty();
  }

  private Set<UUID> add(final int count, final UnitType type, final Territory to) {
    final List<Unit> units = type.create(count, british);
    gameData.performChange(ChangeFactory.addUnits(to, units));
    return units.stream().map(Unit::getId).collect(Collectors.toSet());
  }

  private static Set<UUID> union(final Collection<UUID> first, final Collection<UUID> second) {
    return Stream.concat(first.stream(), second.stream()).collect(Collectors.toSet());
  }

  @Test
  void troopsLoadedTogetherSailOnToDifferentSeaZones() {
    final Set<UUID> someTroops = add(2, infantry, egypt);
    final Set<UUID> otherTroops = add(2, infantry, egypt);
    final List<UUID> ships = List.copyOf(pick(2, transport, redSea));
    for (final List<UUID> assigned : List.of(ships, ships.reversed())) {
      final TurnPlan load =
          TurnPlan.EMPTY.withMove(union(someTroops, otherTroops), route(egypt, redSea));
      final Set<UUID> loading = Set.of(load.moves().getFirst().id());
      final TurnPlan plan =
          load.withMoveAfter(
                  loading,
                  union(someTroops, Set.of(assigned.getFirst())),
                  route(redSea, mozambiqueSeaZone))
              .withMoveAfter(
                  loading,
                  union(otherTroops, Set.of(assigned.getLast())),
                  route(redSea, mozambiqueSeaZone, southAfricaSeaZone));

      assertThat(mover.makeAllMoves(plan)).isEmpty();

      assertThat(unitsIn(mozambiqueSeaZone)).containsAll(someTroops).contains(assigned.getFirst());
      assertThat(unitsIn(southAfricaSeaZone)).containsAll(otherTroops).contains(assigned.getLast());
      for (int i = moveDelegate.getMovesMade().size() - 1; i >= 0; i--) {
        moveDelegate.undoMove(i);
      }
    }
  }

  @Test
  void troopsWithoutAnOnwardMoveLeaveThePlannedTransportToTheOthers() {
    final Set<UUID> sailing = add(2, infantry, egypt);
    final Set<UUID> staying = add(2, infantry, egypt);
    final Set<UUID> ship = pick(1, transport, redSea);
    final TurnPlan load = TurnPlan.EMPTY.withMove(union(sailing, staying), route(egypt, redSea));
    final TurnPlan plan =
        load.withMoveAfter(
            Set.of(load.moves().getFirst().id()),
            union(sailing, ship),
            route(redSea, mozambiqueSeaZone));

    assertThat(mover.makeAllMoves(plan)).isEmpty();

    assertThat(unitsIn(mozambiqueSeaZone)).containsAll(sailing).containsAll(ship);
    assertThat(unitsIn(redSea)).containsAll(staying);
  }

  @Test
  void aTransportThatArrivesNextToASubmarineSailsOnInTheNonCombatMove() {
    start("britishNonCombatMove");
    gameData.getProperties().set(Constants.IGNORE_SUB_IN_MOVEMENT, true);
    gameData.performChange(ChangeFactory.addUnits(redSea, submarine.create(1, germans)));
    final Unit ship = transport.create(1, british).getFirst();
    gameData.performChange(ChangeFactory.addUnits(mozambiqueSeaZone, List.of(ship)));
    final Set<UUID> ships = Set.of(ship.getId());
    final Set<UUID> tank = pick(1, armour, egypt);
    final TurnPlan arrive = TurnPlan.EMPTY.withMove(ships, route(mozambiqueSeaZone, redSea));
    final TurnPlan load = arrive.withMove(tank, route(egypt, redSea));
    final TurnPlan plan =
        load.withMoveAfter(
            load.moves().stream().map(PlannedMove::id).collect(Collectors.toSet()),
            union(tank, ships),
            route(redSea, mozambiqueSeaZone));

    assertThat(mover.makeAllMoves(plan)).isEmpty();

    assertThat(unitsIn(mozambiqueSeaZone)).containsAll(union(tank, ships));
  }

  @Test
  void loadingNextToAnIgnoredSubmarineIsNoFightToStayFor() {
    gameData.getProperties().set(Constants.IGNORE_SUB_IN_MOVEMENT, true);
    gameData.performChange(ChangeFactory.addUnits(redSea, submarine.create(1, germans)));
    final Set<UUID> tank = pick(1, armour, egypt);
    final TurnPlan load = TurnPlan.EMPTY.withMove(tank, route(egypt, redSea));
    final TurnPlan plan =
        load.withMoveAfter(
            Set.of(load.moves().getFirst().id()),
            union(tank, pick(1, transport, redSea)),
            route(redSea, mozambiqueSeaZone));

    assertThat(mover.makeAllMoves(plan)).isEmpty();

    assertThat(unitsIn(mozambiqueSeaZone)).containsAll(tank);
  }

  @Test
  void bonusMovementOnlyCountsForThisTurn() {
    final Set<UUID> infantryman = add(1, infantry, egypt);
    gameData.performChange(
        ChangeFactory.unitPropertyChange(
            gameData.getUnits().get(infantryman.iterator().next()),
            1,
            Unit.PropertyName.BONUS_MOVEMENT));
    final TurnPlan plan =
        TurnPlan.EMPTY.withMove(infantryman, route(egypt, eastAfrica, kenya, southAfrica, angola));

    assertThat(getTripsLeft(plan).getFirst().stops())
        .containsExactly(new Stop(2, 1), new Stop(3, 2), new Stop(4, 3));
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

  @Test
  void aCarrierTakesTheFightersOfAnAllyAlong() {
    final Unit ship = carrier.create(1, british).getFirst();
    final Unit alliedFighter = fighter.create(1, GameDataTestUtil.americans(gameData)).getFirst();
    gameData.performChange(ChangeFactory.addUnits(mozambiqueSeaZone, List.of(ship, alliedFighter)));
    final TurnPlan plan =
        TurnPlan.EMPTY.withMove(Set.of(ship.getId()), route(mozambiqueSeaZone, redSea));

    assertThat(mover.makeAllMoves(plan)).isEmpty();

    assertThat(unitsIn(redSea)).contains(ship.getId(), alliedFighter.getId());
  }

  @Test
  void aNetworkClientPlansOnFromTheBoardThatTheHostHas() throws Exception {
    final Unit infantryman = infantry.create(1, british).getFirst();
    gameData.performChange(ChangeFactory.addUnits(kenya, List.of(infantryman)));
    final GameData client =
        GameDataUtils.cloneGameData(gameData, GameDataManager.Options.forSaveGame()).orElseThrow();
    final IMoveDelegate host = mock(IMoveDelegate.class);
    when(host.getMovesMade()).thenAnswer(call -> moveDelegate.getMovesMade());
    when(host.performMove(any()))
        .thenAnswer(
            call ->
                moveDelegate.performMove(
                    GameDataUtils.translateIntoOtherGameData(call.getArgument(0), gameData)));
    final Set<UUID> troops = Set.of(infantryman.getId());
    final Set<UUID> ship = pick(1, transport, redSea);
    final TurnPlan arrive =
        TurnPlan.EMPTY
            .withMove(ship, route(redSea, mozambiqueSeaZone))
            .withMove(troops, route(kenya, mozambiqueSeaZone));
    final TurnPlan sail =
        arrive.withMoveAfter(
            arrive.moves().stream().map(PlannedMove::id).collect(Collectors.toSet()),
            Sets.union(troops, ship),
            route(mozambiqueSeaZone, redSea));
    final Set<UUID> tank = pick(1, armour, egypt);
    final TurnPlan drive = sail.withMove(tank, route(egypt, eastAfrica, kenya));
    final TurnPlan plan =
        drive.withMoveAfter(Set.of(drive.moves().getLast().id()), tank, route(kenya, southAfrica));

    try (ScheduledExecutorService network = Executors.newSingleThreadScheduledExecutor()) {
      gameData.addDataChangeListener(
          change -> {
            final Change received = GameDataUtils.translateIntoOtherGameData(change, client);
            network.schedule(() -> client.performChange(received), 50, TimeUnit.MILLISECONDS);
          });

      assertThat(new TurnPlanMover(client, host).makeAllMoves(plan)).isEmpty();
    }

    assertThat(unitsIn(redSea)).containsAll(troops);
    assertThat(unitsIn(kenya)).containsAll(tank);
  }
}
