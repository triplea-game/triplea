package games.strategy.triplea.ui.panel.move;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.TransportTracker;
import games.strategy.triplea.delegate.UndoableMove;
import games.strategy.triplea.delegate.data.MustMoveWithDetails;
import games.strategy.triplea.delegate.move.validation.MoveValidator;
import games.strategy.triplea.util.TransportUtils;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.AllArgsConstructor;
import org.triplea.java.collections.CollectionUtils;

/**
 * Plans how land units cross the sea in one gesture of the player: load the transports next to
 * them, sail, and unload. Each leg is an ordinary move, so the host checks it like any other.
 */
@AllArgsConstructor
final class SeaLiftPlanner {
  private final GameData data;
  private final GamePlayer player;
  private final boolean nonCombat;
  private final List<UndoableMove> undoableMoves;

  /**
   * A planned crossing.
   *
   * @param route The whole way of the land units.
   * @param units The land units that cross, which may be fewer than asked for.
   * @param moves The legs, in the order to perform them.
   */
  record SeaLift(Route route, Collection<Unit> units, List<MoveDescription> moves) {}

  /**
   * Finds the best crossing: the one that takes the most units, then one that avoids enemy units
   * where it unloads, then the shortest.
   *
   * @param waypoints Territories to pass, in order. The units load in the first one.
   * @param end The sea zone to stop in, or the land to unload to.
   * @param pickedTransports The transports to use where they are in the loading sea zone. Without
   *     any there, all of the player's transports in it can be used.
   * @return Empty when no unit can cross.
   */
  Optional<SeaLift> plan(
      final Territory start,
      final List<Territory> waypoints,
      final Territory end,
      final Collection<Unit> units,
      final Collection<Unit> pickedTransports) {
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      if (start.isWater()
          || !units.stream().allMatch(Matches.unitIsLand().and(Matches.unitCanBeTransported()))
          || !canEnd(end)) {
        return Optional.empty();
      }
      final List<SeaLift> lifts = new ArrayList<>();
      for (final Territory loadZone : getLoadZones(start, waypoints)) {
        final List<Unit> transports = getTransports(loadZone, pickedTransports);
        if (transports.isEmpty()) {
          continue;
        }
        for (final Route sail : getSailRoutes(loadZone, waypoints, end, transports)) {
          planLift(start, sail, end, units, transports).ifPresent(lifts::add);
        }
      }
      return lifts.stream()
          .min(
              Comparator.comparingInt((SeaLift lift) -> -lift.units().size())
                  .thenComparing(lift -> hasEnemyWhereItStops(lift, end))
                  .thenComparingInt(lift -> lift.route().numberOfSteps()));
    }
  }

  private boolean canEnd(final Territory end) {
    return end.isWater()
        || (Matches.territoryIsPassableAndNotRestrictedAndOkByRelationships(
                    player, !nonCombat, true, false, false, false)
                .test(end)
            && (!nonCombat
                || Matches.territoryIsNeutralButNotWater()
                    .or(Matches.isTerritoryEnemy(player))
                    .negate()
                    .test(end)));
  }

  private boolean hasEnemyWhereItStops(final SeaLift lift, final Territory end) {
    final Territory lastSeaZone = end.isWater() ? end : lift.route().getTerritoryBeforeEnd();
    return Matches.territoryHasEnemyUnits(player).test(lastSeaZone);
  }

  private List<Territory> getLoadZones(final Territory start, final List<Territory> waypoints) {
    return getSeaZonesNextTo(start).stream()
        .filter(zone -> waypoints.isEmpty() || zone.equals(waypoints.getFirst()))
        .toList();
  }

  private List<Territory> getSeaZonesNextTo(final Territory land) {
    // Sorted, so that equally good crossings give the same result each time.
    return data.getMap().getNeighbors(land, Matches.territoryIsWater()).stream()
        .sorted(Comparator.comparing(Territory::getName))
        .toList();
  }

  private List<Unit> getTransports(
      final Territory loadZone, final Collection<Unit> pickedTransports) {
    final List<Unit> transports =
        loadZone.getMatches(Matches.unitIsSeaTransport().and(Matches.unitIsOwnedBy(player)));
    final List<Unit> picked = CollectionUtils.getMatches(transports, pickedTransports::contains);
    return picked.isEmpty() ? transports : picked;
  }

  /** Returns the ways to sail from the loading sea zone, which have no steps when staying in it. */
  private List<Route> getSailRoutes(
      final Territory loadZone,
      final List<Territory> waypoints,
      final Territory end,
      final Collection<Unit> transports) {
    final List<Territory> stopovers =
        waypoints.stream().skip(1).filter(Predicate.not(end::equals)).toList();
    if (!stopovers.stream().allMatch(Territory::isWater)) {
      return List.of();
    }
    final List<Territory> lastSeaZones = end.isWater() ? List.of(end) : getSeaZonesNextTo(end);
    return lastSeaZones.stream()
        .map(lastSeaZone -> getSailRoute(loadZone, stopovers, lastSeaZone, transports))
        .flatMap(Optional::stream)
        .toList();
  }

  private Optional<Route> getSailRoute(
      final Territory loadZone,
      final List<Territory> stopovers,
      final Territory lastSeaZone,
      final Collection<Unit> transports) {
    final Set<Territory> stops = new LinkedHashSet<>(stopovers);
    stops.add(lastSeaZone);
    Route sail = new Route(loadZone);
    for (final Territory stop : stops) {
      if (stop.equals(sail.getEnd())) {
        continue;
      }
      final Optional<Route> longer =
          Route.join(
              sail,
              MoveValidator.getBestRoute(sail.getEnd(), stop, data, player, transports, true)
                  .orElse(null));
      if (longer.isEmpty()) {
        return Optional.empty();
      }
      sail = longer.get();
    }
    return Optional.of(sail);
  }

  private Optional<SeaLift> planLift(
      final Territory start,
      final Route sail,
      final Territory end,
      final Collection<Unit> units,
      final Collection<Unit> transports) {
    final Map<Unit, Unit> unitsToTransports = assignTransports(units, transports, sail, end);
    if (unitsToTransports.isEmpty()) {
      return Optional.empty();
    }
    final List<Unit> cargo = List.copyOf(unitsToTransports.keySet());
    final List<Unit> fleet = withDependents(Set.copyOf(unitsToTransports.values()), sail);
    final Route load = new Route(start, sail.getStart());
    final MoveDescription loadMove = new MoveDescription(cargo, load, unitsToTransports);
    if (!isValid(loadMove)) {
      return Optional.empty();
    }
    final List<MoveDescription> moves = new ArrayList<>(List.of(loadMove));
    Optional<Route> route = Optional.of(load);
    if (sail.hasSteps()) {
      // The units to load are not aboard yet, so only the fleet can be checked.
      if (!isValid(new MoveDescription(fleet, sail))) {
        return Optional.empty();
      }
      moves.add(new MoveDescription(Stream.concat(fleet.stream(), cargo.stream()).toList(), sail));
      route = Route.join(load, sail);
    }
    if (!end.isWater()) {
      final Route unload = new Route(sail.getEnd(), end);
      if (moveValidator().getReasonNotToUnload(sail.getEnd(), fleet, end, player).isPresent()) {
        return Optional.empty();
      }
      moves.add(new MoveDescription(cargo, unload));
      route = Route.join(route.orElse(null), unload);
    }
    return route.map(wholeRoute -> new SeaLift(wholeRoute, cargo, moves));
  }

  private boolean isValid(final MoveDescription move) {
    return moveValidator().validateMove(move, player, undoableMoves).isMoveValid();
  }

  private MoveValidator moveValidator() {
    return new MoveValidator(data, nonCombat);
  }

  /** Adds what is aboard the transports already, since it sails along. */
  private List<Unit> withDependents(final Collection<Unit> transports, final Route sail) {
    final MustMoveWithDetails mustMoveWith =
        MoveValidator.getMustMoveWith(sail.getStart(), Map.of(), player);
    final Set<Unit> fleet = new LinkedHashSet<>(transports);
    transports.forEach(it -> fleet.addAll(mustMoveWith.getMustMoveWithForUnit(it)));
    return List.copyOf(fleet);
  }

  /**
   * Returns a map of unit -> transport, without the units that no transport can bring to the end.
   */
  private Map<Unit, Unit> assignTransports(
      final Collection<Unit> units,
      final Collection<Unit> transports,
      final Route sail,
      final Territory end) {
    final List<Unit> usableTransports =
        transports.stream()
            .filter(it -> sail.hasNoSteps() || Matches.unitHasEnoughMovementForRoute(sail).test(it))
            .filter(it -> canLoadAndUnload(it, sail.getStart(), end))
            .sorted(getPreferredTransportsComparator(sail.getStart()))
            .toList();
    final BiPredicate<Unit, Unit> canGoAshoreFrom =
        (unit, transport) ->
            !Matches.isTerritoryEnemy(player).test(end)
                || unit.getUnitAttachment().canInvadeFrom(transport);
    final List<Unit> usableUnits =
        units.stream()
            .filter(Matches.unitHasNotMoved())
            .filter(
                it -> usableTransports.stream().anyMatch(ship -> canGoAshoreFrom.test(it, ship)))
            .collect(Collectors.toList());
    if (!end.isWater()) {
      usableUnits.removeIf(it -> !Matches.territoryEffectsAllowUnits(List.of(it)).test(end));
      usableUnits.removeIf(Matches.unitHasRequiredUnitsToMove(end).negate());
      usableUnits.removeAll(
          MoveValidator.getUnitsOverStackingLimit(
              usableUnits, new Route(sail.getEnd(), end), player));
    }
    final Map<Unit, Unit> unitsToTransports =
        new HashMap<>(TransportUtils.mapTransportsToLoadInOrder(usableUnits, usableTransports));
    unitsToTransports.entrySet().removeIf(it -> !canGoAshoreFrom.test(it.getKey(), it.getValue()));
    return unitsToTransports;
  }

  private boolean canLoadAndUnload(
      final Unit transport, final Territory loadZone, final Territory end) {
    final boolean canLoad =
        !TransportTracker.hasTransportUnloadedInPreviousPhase(transport)
            && !TransportTracker.isTransportLoadRestrictedAfterCombat(transport)
            && !TransportTracker.isTransportUnloadRestrictedToAnotherTerritory(transport, loadZone);
    // After combat, a transport that loads can't unload in the same phase.
    return canLoad && (end.isWater() || !nonCombat || !transport.getWasInCombat());
  }

  /**
   * Keeps the more useful ships free: cargo that is aboard already would sail along unasked, and a
   * ship that bombards may be wanted elsewhere.
   */
  private Comparator<Unit> getPreferredTransportsComparator(final Territory loadZone) {
    return Comparator.comparing((Unit it) -> it.isTransporting(loadZone))
        .thenComparing(Matches.unitCanBombard(player)::test)
        .thenComparingInt(TransportTracker::getAvailableCapacity)
        .thenComparing(Unit::getMovementLeft);
  }
}
