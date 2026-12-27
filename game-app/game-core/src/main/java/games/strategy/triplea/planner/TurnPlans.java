package games.strategy.triplea.planner;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameSequence;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.UndoableMove;
import games.strategy.triplea.delegate.move.validation.MoveValidator;
import games.strategy.triplea.planner.MoveAdder.Travellers;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.annotation.Nullable;

/**
 * The plans of the players on this computer, for one game. Every change is saved at once.
 *
 * <p>During a move phase, these are the plans from its start: what is left of them follows from the
 * moves made.
 */
public class TurnPlans {
  private final GameData gameData;
  private final Collection<GamePlayer> localPlayers;
  private final TurnPlanFiles files;
  private final Map<String, TurnPlan> plansByPlayer;
  private List<Leg> movesMade = List.of();
  private final Map<PlannedMove, String> refusals = new LinkedHashMap<>();
  private @Nullable GamePlayer lastMover;
  private boolean isMovePhase = false;

  /**
   * @param localPlayers The players of the people on this computer.
   */
  public TurnPlans(
      final GameData gameData,
      final Collection<GamePlayer> localPlayers,
      final TurnPlanFiles files) {
    this.gameData = gameData;
    this.localPlayers = List.copyOf(localPlayers);
    this.files = files;
    plansByPlayer = new HashMap<>(files.load(gameData.getUnits().getUnits()));
  }

  /**
   * Returns whose moves can be planned now. During the turn of a player on this computer it leaves
   * out their enemies, who may be other people that share the screen.
   */
  public Collection<GamePlayer> getPlanningPlayers() {
    try (GameData.Unlocker ignored = gameData.acquireReadLock()) {
      // null in steps of the whole game, eg: the end of a round
      final @Nullable GamePlayer playerAtTurn = gameData.getSequence().getStep().getPlayerId();
      return playerAtTurn != null && localPlayers.contains(playerAtTurn)
          ? localPlayers.stream()
              .filter(player -> player.equals(playerAtTurn) || player.isAllied(playerAtTurn))
              .toList()
          : localPlayers;
    }
  }

  public TurnPlan getPlan(final GamePlayer player) {
    return plansByPlayer.getOrDefault(player.getName(), TurnPlan.EMPTY);
  }

  /** Tells which moves were made in the current move phase. */
  public void setMovesMade(final List<UndoableMove> moves) {
    movesMade = TurnPlanMover.toLegs(moves);
  }

  /** Returns what the planning players still have to do. */
  public List<PlannedTrip> getTripsLeft() {
    return getTripsLeft(plansByPlayer);
  }

  /** Returns what would be to do after {@link #addMove}. */
  public List<PlannedTrip> getTripsWith(
      final Set<UUID> arrivals, final Collection<Unit> units, final Route route) {
    final Map<String, TurnPlan> plans = new HashMap<>(plansByPlayer);
    plans.put(ownerOf(units).getName(), withMove(arrivals, units, route));
    return getTripsLeft(plans);
  }

  private List<PlannedTrip> getTripsLeft(final Map<String, TurnPlan> plans) {
    return getPlanningPlayers().stream()
        .map(player -> plans.getOrDefault(player.getName(), TurnPlan.EMPTY))
        .flatMap(plan -> TurnPlanMover.getTripsLeft(gameData, plan, movesMade).stream())
        .toList();
  }

  /** Finds the way these units would take. Troops at sea stay on board as long as they can. */
  public Optional<Route> findRoute(
      final Territory start, final Territory end, final Collection<Unit> units) {
    try (GameData.Unlocker ignored = gameData.acquireReadLock()) {
      final boolean isLanding =
          start.isWater() && !end.isWater() && units.stream().noneMatch(Matches.unitIsAir());
      return (isLanding ? findRouteOverSea(start, end, units) : Optional.<Route>empty())
          .or(() -> findBestRoute(start, end, units));
    }
  }

  private Optional<Route> findRouteOverSea(
      final Territory start, final Territory end, final Collection<Unit> units) {
    return gameData.getMap().getNeighbors(end, Territory::isWater).stream()
        .flatMap(
            coast ->
                coast.equals(start)
                    ? Stream.of(new Route(start, end))
                    : findBestRoute(start, coast, units).stream()
                        .filter(
                            route ->
                                route.getAllTerritories().stream().allMatch(Territory::isWater))
                        .map(
                            route ->
                                new Route(
                                    Stream.concat(
                                            route.getAllTerritories().stream(), Stream.of(end))
                                        .toList())))
        .min(Comparator.comparingInt(Route::numberOfSteps));
  }

  private Optional<Route> findBestRoute(
      final Territory start, final Territory end, final Collection<Unit> units) {
    return MoveValidator.getBestRoute(start, end, gameData, ownerOf(units), units, true);
  }

  /**
   * Plans a move. It replaces what was planned for these units from there on.
   *
   * @param arrivals The planned moves that bring units to the start of the route; units that none
   *     of them brings are there now.
   */
  public void addMove(final Set<UUID> arrivals, final Collection<Unit> units, final Route route) {
    plansByPlayer.put(ownerOf(units).getName(), withMove(arrivals, units, route));
    save();
  }

  private TurnPlan withMove(
      final Set<UUID> arrivals, final Collection<Unit> units, final Route route) {
    final TurnPlan plan = getPlan(ownerOf(units));
    final Set<Unit> travellers = new HashSet<>(units);
    final Set<UUID> allArrivals = new HashSet<>(arrivals);
    try (GameData.Unlocker ignored = gameData.acquireReadLock()) {
      units.forEach(unit -> travellers.addAll(getCargo(unit, route.getStart(), plan)));
      final List<Unit> troops = units.stream().filter(Matches.unitIsLand()).toList();
      final Optional<Territory> seaZone =
          route.getAllTerritories().stream().filter(Territory::isWater).findFirst();
      if (!troops.isEmpty()
          && seaZone.isPresent()
          && units.stream().noneMatch(Matches.unitIsSeaTransport())) {
        final Map<UUID, String> plannedLocations =
            plan.afterMoving(movesMade)
                .getLocationsAfter(TurnPlanMover.getLocations(gameData, movesMade));
        final Collection<Unit> transports =
            findTransports(troops, seaZone.get().getName(), plannedLocations, plan);
        travellers.addAll(transports);
        plan.moves().stream()
            .filter(move -> Collections.disjoint(move.units(), idsOf(troops, unit -> true)))
            .filter(move -> transports.stream().map(Unit::getId).anyMatch(move.units()::contains))
            .forEach(move -> allArrivals.add(move.id()));
      }
      return MoveAdder.addMoves(
          plan,
          allArrivals,
          new Travellers(
              idsOf(travellers, Matches.unitIsLand()),
              idsOf(travellers, Matches.unitIsSea()),
              idsOf(travellers, Matches.unitIsAir())),
          route.getAllTerritories().stream().map(Territory::getName).toList(),
          name -> gameData.getMap().getTerritoryOrThrow(name).isWater());
    }
  }

  /** Leaves out troops that will have got off by themselves. */
  private static Collection<Unit> getCargo(
      final Unit transport, final Territory territory, final TurnPlan plan) {
    return transport.getTransporting(territory).stream()
        .filter(
            unit ->
                plan.moves().stream()
                    .map(PlannedMove::units)
                    .filter(units -> units.contains(unit.getId()))
                    .findFirst()
                    .map(units -> units.contains(transport.getId()))
                    .orElse(true))
        .toList();
  }

  /** Prefers transports that no other troops are to sail on. */
  private Collection<Unit> findTransports(
      final Collection<Unit> troops,
      final String seaZone,
      final Map<UUID, String> locations,
      final TurnPlan plan) {
    final Predicate<Unit> isOwnTransport =
        Matches.unitIsSeaTransport().and(Matches.unitIsOwnedBy(ownerOf(troops)));
    final List<Unit> transports =
        locations.entrySet().stream()
            .filter(location -> location.getValue().equals(seaZone))
            .map(location -> gameData.getUnits().get(location.getKey()))
            .filter(isOwnTransport)
            .toList();
    final Set<UUID> troopIds = idsOf(troops, unit -> true);
    final Set<UUID> sailingWithOthers =
        plan.moves().stream()
            .map(PlannedMove::units)
            .filter(
                units ->
                    units.stream()
                        .filter(unit -> !troopIds.contains(unit))
                        .map(gameData.getUnits()::get)
                        .anyMatch(Matches.unitIsLand()))
            .flatMap(Set::stream)
            .collect(Collectors.toSet());
    final List<Unit> free =
        transports.stream().filter(unit -> !sailingWithOthers.contains(unit.getId())).toList();
    return MoveAdder.findTransports(troops, free, transports);
  }

  /** Removes a move, and what its units would do after it. */
  public void removeMove(final PlannedMove move) {
    plansByPlayer.replaceAll((player, plan) -> remove(plan, move));
    save();
  }

  private static TurnPlan remove(final TurnPlan plan, final PlannedMove move) {
    return plan.moves().stream().anyMatch(other -> other.id().equals(move.id()))
        ? plan.without(move.id(), move.units())
        : plan;
  }

  /** Whether the move can be made now, as far as movement and transports go. */
  public boolean canStart(final PlannedTrip trip) {
    return TurnPlanMover.canStart(trip, TurnPlanMover.getLocations(gameData, movesMade));
  }

  public void addRefusals(final Map<PlannedMove, String> newRefusals) {
    refusals.putAll(newRefusals);
  }

  /** Returns why a move was refused this turn, if it was. */
  public Optional<String> getRefusal(final PlannedMove move) {
    return refusals.entrySet().stream()
        .filter(refusal -> isSameMove(refusal.getKey(), move))
        .map(Map.Entry::getValue)
        .findFirst();
  }

  /** Some of the units can be lost after the refusal. */
  private static boolean isSameMove(final PlannedMove refused, final PlannedMove move) {
    return refused.id().equals(move.id())
        && refused.route().equals(move.route())
        && !Collections.disjoint(refused.units(), move.units());
  }

  /**
   * Must be called when the game goes to another step. After a move phase, what is left becomes the
   * new plan. After the last one of a turn, moves that were refused in it are removed.
   *
   * @return Why the removed moves were refused.
   */
  public Map<PlannedMove, String> updateStep() {
    if (isMovePhase) {
      finishMovePhase();
    }
    final boolean isTurnMoving;
    try (GameData.Unlocker ignored = gameData.acquireReadLock()) {
      final GameSequence sequence = gameData.getSequence();
      isTurnMoving = lastMover != null && hasMovePhaseLeft(sequence, lastMover);
      isMovePhase = GameStep.isMoveStepName(sequence.getStep().getName());
      if (isMovePhase) {
        lastMover = sequence.getStep().getPlayerId();
      }
    }
    return isTurnMoving ? Map.of() : removeRefusedMoves();
  }

  /** Whether the player moves in the current step, or in one that follows it in the same turn. */
  private static boolean hasMovePhaseLeft(final GameSequence sequence, final GamePlayer player) {
    return IntStream.range(sequence.getStepIndex(), sequence.size())
        .mapToObj(sequence::getStep)
        .takeWhile(step -> player.equals(step.getPlayerId()))
        .anyMatch(step -> GameStep.isMoveStepName(step.getName()));
  }

  private void finishMovePhase() {
    final Map<UUID, String> locations = TurnPlanMover.getLocations(gameData, movesMade);
    plansByPlayer.replaceAll(
        (player, plan) -> plan.afterMoving(movesMade).keepReachable(locations));
    movesMade = List.of();
    save();
  }

  private Map<PlannedMove, String> removeRefusedMoves() {
    final Map<PlannedMove, String> removed = new LinkedHashMap<>();
    plansByPlayer.values().stream()
        .flatMap(plan -> plan.moves().stream())
        .forEach(move -> getRefusal(move).ifPresent(refusal -> removed.put(move, refusal)));
    refusals.clear();
    removed.keySet().forEach(this::removeMove);
    return removed;
  }

  private void save() {
    files.save(gameData.getUnits().getUnits(), plansByPlayer);
  }

  private static GamePlayer ownerOf(final Collection<Unit> units) {
    return units.iterator().next().getOwner();
  }

  private static Set<UUID> idsOf(final Collection<Unit> units, final Predicate<Unit> match) {
    return units.stream().filter(match).map(Unit::getId).collect(Collectors.toSet());
  }
}
