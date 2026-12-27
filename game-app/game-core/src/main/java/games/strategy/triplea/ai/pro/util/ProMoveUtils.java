package games.strategy.triplea.ai.pro.util;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GameMap;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.AbstractAi;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.data.ProTerritory;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.move.validation.MoveValidator;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.triplea.util.Tuple;

/** Pro AI move utilities. */
public final class ProMoveUtils {
  private ProMoveUtils() {}

  /**
   * Calculates normal movement routes (e.g. land, air, sea attack routes, not including amphibious,
   * bombardment, or strategic bombing raid attack routes).
   *
   * @param attackMap Specifies the territories to be attacked.
   * @return The list of moves to perform.
   */
  public static List<MoveDescription> calculateMoveRoutes(
      final ProData proData,
      final GamePlayer player,
      final Map<Territory, ProTerritory> attackMap,
      final boolean isCombatMove) {

    final GameData data = proData.getData();
    final GameMap map = data.getMap();

    // Find all amphib units
    final Set<Unit> amphibUnits =
        attackMap.values().stream()
            .map(ProTerritory::getAmphibAttackMap)
            .map(Map::entrySet)
            .flatMap(Collection::stream)
            .flatMap(e -> Stream.concat(Stream.of(e.getKey()), e.getValue().stream()))
            .collect(Collectors.toSet());

    final var moves = new ArrayList<MoveDescription>();
    // Loop through all territories to attack
    for (final Territory t : attackMap.keySet()) {

      // Loop through each unit that is attacking the current territory
      Tuple<Territory, Unit> lastLandTransport = Tuple.of(null, null);
      for (final Unit u : attackMap.get(t).getUnits()) {

        // Skip amphib units
        if (amphibUnits.contains(u)) {
          continue;
        }

        // Skip if unit is already in move to territory
        final Territory startTerritory = proData.getUnitTerritory(u);
        if (startTerritory == null || startTerritory.equals(t)) {
          continue;
        }

        // Add unit to move list
        final var unitList = new ArrayList<Unit>();
        unitList.add(u);
        if (Matches.unitIsLandTransport().test(u)) {
          lastLandTransport = Tuple.of(startTerritory, u);
        }

        // If carrier has dependent allied fighters then move them too
        if (Matches.unitIsCarrier().test(u)) {
          final Collection<Unit> carrierMustMoveWith =
              MoveValidator.carrierMustMoveWith(startTerritory, player).get(u);
          if (carrierMustMoveWith != null) {
            unitList.addAll(carrierMustMoveWith);
          }
        }

        // Determine route and add to move list
        Optional<Route> optionalRoute = Optional.empty();
        if (unitList.stream().anyMatch(Matches.unitIsSea())) {

          // Sea unit (including carriers with planes)
          final Predicate<Territory> canMoveThrough =
              ProMatches.territoryCanMoveSeaUnitsThrough(player, isCombatMove);
          optionalRoute = map.getRouteForUnit(startTerritory, t, canMoveThrough, u, player);
          if (proData.isBeta() && isCombatMove && Matches.territoryHasEnemyUnits(player).test(t)) {
            optionalRoute =
                optionalRoute.map(r -> enterBattleNextToFactory(r, canMoveThrough, u, player));
          }
        } else if (unitList.stream().allMatch(Matches.unitIsLand())) {
          // Land unit
          optionalRoute =
              map.getRouteForUnit(
                  startTerritory,
                  t,
                  ProMatches.territoryCanMoveLandUnitsThrough(
                      player, u, startTerritory, isCombatMove, List.of()),
                  u,
                  player);
          if (optionalRoute.isEmpty() && startTerritory.equals(lastLandTransport.getFirst())) {
            optionalRoute =
                map.getRouteForUnit(
                    startTerritory,
                    t,
                    ProMatches.territoryCanMoveLandUnitsThrough(
                        player,
                        lastLandTransport.getSecond(),
                        startTerritory,
                        isCombatMove,
                        List.of()),
                    u,
                    player);
          }
        } else if (unitList.stream().allMatch(Matches.unitIsAir())) {
          // Air unit
          optionalRoute =
              map.getRouteForUnit(
                  startTerritory,
                  t,
                  ProMatches.territoryCanMoveAirUnitsAndNoAa(data, player, isCombatMove),
                  u,
                  player);
        }
        if (optionalRoute.isEmpty()) {
          ProLogger.warn(
              data.getSequence().getRound()
                  + "-"
                  + data.getSequence().getStep().getName()
                  + ": route is null (could not calculate route)"
                  + startTerritory
                  + " to "
                  + t
                  + ", units="
                  + unitList);
        } else {
          moves.add(new MoveDescription(unitList, optionalRoute.get()));
        }
      }
    }
    return moves;
  }

  /**
   * Ships can retreat only to the zone they entered the battle from, and there they stay for the
   * turn. So of the routes that cost the same, this takes one that enters from a zone where the
   * ships bought this turn are placed, if there is one.
   */
  private static Route enterBattleNextToFactory(
      final Route route,
      final Predicate<Territory> canMoveThrough,
      final Unit unit,
      final GamePlayer player) {
    // Ships can't retreat to a convoy zone they capture on the way, nor to one still the enemy's.
    final Predicate<Territory> nextToFactory =
        ProMatches.territoryIsWaterAndAdjacentToOwnedFactory(player)
            .and(Matches.isTerritoryEnemyAndNotUnownedWater(player).negate());
    if (route.numberOfSteps() < 2 || nextToFactory.test(route.getTerritoryBeforeEnd())) {
      return route;
    }
    final GameMap map = player.getData().getMap();
    final Territory battle = route.getEnd();
    final Predicate<Territory> entersNextToFactory =
        canMoveThrough.and(t -> nextToFactory.test(t) || !map.getNeighbors(battle).contains(t));
    return map.getRouteForUnit(route.getStart(), battle, entersNextToFactory, unit, player)
        .filter(r -> r.getMovementCost(unit).compareTo(route.getMovementCost(unit)) <= 0)
        // 'ProTerritoryManager' checks these on its own route; 'canMoveThrough' checks neither.
        .filter(r -> ProMatches.routeAllowsUnit(r, unit))
        .filter(r -> ProMatches.routeHasRequiredUnitsToMove(r, unit))
        .orElse(route);
  }

  /**
   * Calculates amphibious movement routes.
   *
   * @param attackMap Specifies the territories to be attacked. Will be updated to reflect any
   *     transports unloading in a specific territory.
   * @return The list of moves to perform.
   */
  public static List<MoveDescription> calculateAmphibRoutes(
      final ProData proData,
      final GamePlayer player,
      final Map<Territory, ProTerritory> attackMap,
      final boolean isCombatMove) {

    final GameData data = proData.getData();
    final GameMap map = data.getMap();

    final MoveBatcher moves = new MoveBatcher();

    // Loop through all territories to attack
    for (final Territory t : attackMap.keySet()) {

      // Loop through each amphib attack map
      final Map<Unit, List<Unit>> amphibAttackMap = attackMap.get(t).getAmphibAttackMap();
      for (final Unit transport : amphibAttackMap.keySet()) {
        int movesLeft = transport.getMovementLeft().intValue();
        Territory transportTerritory = proData.getUnitTerritory(transport);
        moves.newSequence();

        // Check if units are already loaded or not
        final var loadedUnits = new ArrayList<Unit>();
        final var remainingUnitsToLoad = new ArrayList<Unit>();

        if (transport.isTransporting(transportTerritory)) {
          loadedUnits.addAll(amphibAttackMap.get(transport));
        } else {
          remainingUnitsToLoad.addAll(amphibAttackMap.get(transport));
        }

        // Load units and move transport
        while (movesLeft >= 0) {

          // Load adjacent units if no enemies present in transport territory
          if (Matches.territoryHasEnemyUnits(player).negate().test(transportTerritory)) {
            final var unitsToRemove = new ArrayList<Unit>();
            for (final Unit amphibUnit : remainingUnitsToLoad) {
              final Territory unitTerritory = proData.getUnitTerritory(amphibUnit);
              if (map.getDistance(transportTerritory, unitTerritory) == 1) {
                final Route route = new Route(unitTerritory, transportTerritory);
                moves.addTransportLoad(amphibUnit, route, transport);
                unitsToRemove.add(amphibUnit);
                loadedUnits.add(amphibUnit);
              }
            }
            for (final Unit u : unitsToRemove) {
              remainingUnitsToLoad.remove(u);
            }
          }

          // Move transport if I'm not already at the end or out of moves
          final Territory unloadTerritory =
              attackMap.get(t).getTransportTerritoryMap().get(transport);
          int distanceFromEnd = map.getDistance(transportTerritory, t);
          if (t.isWater()) {
            distanceFromEnd++;
          }
          final Predicate<Territory> canMoveSeaThrough =
              ProMatches.territoryCanMoveSeaUnitsThrough(player, isCombatMove);
          if (isCombatMove
              && movesLeft > 0
              && remainingUnitsToLoad.isEmpty()
              && unloadTerritory != null
              && !unloadTerritory.equals(transportTerritory)
              && unloadTerritory.isWater()
              && !canMoveSeaThrough.test(unloadTerritory)
              && proData.canLandBehindSeaBattle()) {
            // Sail into the enemy-held unload zone that the combat move attacks.
            final Optional<Route> route =
                map.getRouteForUnit(
                    transportTerritory,
                    unloadTerritory,
                    canMoveSeaThrough.or(unloadTerritory::equals),
                    transport,
                    player);
            if (route.isPresent() && route.get().numberOfSteps() <= movesLeft) {
              final Territory next = route.get().getSteps().get(0);
              final var unitsToMove = new ArrayList<Unit>();
              unitsToMove.add(transport);
              unitsToMove.addAll(loadedUnits);
              moves.addMove(unitsToMove, new Route(transportTerritory, next));
              transportTerritory = next;
              movesLeft--;
              continue;
            }
          }
          if (movesLeft > 0
              && (distanceFromEnd > 1
                  || !remainingUnitsToLoad.isEmpty()
                  || (unloadTerritory != null && !unloadTerritory.equals(transportTerritory)))) {
            final Set<Territory> neighbors =
                map.getNeighbors(
                    transportTerritory,
                    ProMatches.territoryCanMoveSeaUnitsThrough(player, isCombatMove));
            Territory territoryToMoveTo = null;
            int minUnitDistance = Integer.MAX_VALUE;
            // Used to move to farthest away loading territory first
            int maxDistanceFromEnd = Integer.MIN_VALUE;
            MoveValidator moveValidator = new MoveValidator(data, !isCombatMove);
            for (final Territory neighbor : neighbors) {
              final Route route = new Route(transportTerritory, neighbor);
              if (moveValidator.validateCanal(route, List.of(transport), player) != null
                  || !ProMatches.routeAllowsUnit(route, transport)) {
                continue;
              }
              int distanceFromUnloadTerritory = 0;
              if (unloadTerritory != null) {
                distanceFromUnloadTerritory =
                    map.getDistanceIgnoreEndForCondition(
                        neighbor,
                        unloadTerritory,
                        ProMatches.territoryCanMoveSeaUnitsThrough(player, isCombatMove));
              }
              int neighborDistanceFromEnd =
                  map.getDistanceIgnoreEndForCondition(
                      neighbor,
                      t,
                      ProMatches.territoryCanMoveSeaUnitsThrough(player, isCombatMove));
              if (t.isWater()) {
                neighborDistanceFromEnd++;
              }
              int maxUnitDistance = 0;
              for (final Unit u : remainingUnitsToLoad) {
                final int distance = map.getDistance(neighbor, proData.getUnitTerritory(u));
                if (distance > maxUnitDistance) {
                  maxUnitDistance = distance;
                }
              }
              if (neighborDistanceFromEnd <= movesLeft
                  && maxUnitDistance <= minUnitDistance
                  && distanceFromUnloadTerritory < movesLeft
                  && (maxUnitDistance < minUnitDistance
                      || (maxUnitDistance > 1 && neighborDistanceFromEnd > maxDistanceFromEnd)
                      || (maxUnitDistance <= 1 && neighborDistanceFromEnd < maxDistanceFromEnd))) {
                territoryToMoveTo = neighbor;
                minUnitDistance = maxUnitDistance;
                if (neighborDistanceFromEnd > maxDistanceFromEnd) {
                  maxDistanceFromEnd = neighborDistanceFromEnd;
                }
              }
            }
            if (territoryToMoveTo != null) {
              final var unitsToMove = new ArrayList<Unit>();
              unitsToMove.add(transport);
              unitsToMove.addAll(loadedUnits);
              moves.addMove(unitsToMove, new Route(transportTerritory, territoryToMoveTo));
              transportTerritory = territoryToMoveTo;
            }
          }
          movesLeft--;
        }
        if (!remainingUnitsToLoad.isEmpty()) {
          ProLogger.warn(
              data.getSequence().getRound()
                  + "-"
                  + data.getSequence().getStep().getName()
                  + ": "
                  + t
                  + ", remainingUnitsToLoad="
                  + remainingUnitsToLoad);
        }

        // Set territory transport is moving to
        attackMap.get(t).getTransportTerritoryMap().put(transport, transportTerritory);

        // Unload transport
        if (!loadedUnits.isEmpty() && !t.isWater()) {
          final Route route = new Route(transportTerritory, t);
          moves.addMove(loadedUnits, route);
        }
      }
    }

    return moves.batchMoves();
  }

  /**
   * Calculates bombardment movement routes.
   *
   * @param attackMap Specifies the territories to be attacked.
   * @return The list of moves to perform.
   */
  public static List<MoveDescription> calculateBombardMoveRoutes(
      final ProData proData,
      final GamePlayer player,
      final Map<Territory, ProTerritory> attackMap) {

    final GameState data = proData.getData();
    final GameMap map = data.getMap();

    final var moves = new ArrayList<MoveDescription>();

    // Loop through all territories to attack
    for (final ProTerritory t : attackMap.values()) {

      // Loop through each unit that is attacking the current territory
      for (final Unit u : t.getBombardTerritoryMap().keySet()) {
        final Territory bombardFromTerritory = t.getBombardTerritoryMap().get(u);

        // Skip if unit is already in move to territory
        final Territory startTerritory = proData.getUnitTerritory(u);
        if (startTerritory == null || startTerritory.equals(bombardFromTerritory)) {
          continue;
        }

        // Determine route and add to move list
        if (ProMatches.unitCanBeMovedAndIsOwnedSea(player, true).test(u)) {
          // Naval unit
          map.getRouteForUnit(
                  startTerritory,
                  bombardFromTerritory,
                  ProMatches.territoryCanMoveSeaUnitsThrough(player, true),
                  u,
                  player)
              .ifPresent(route -> moves.add(new MoveDescription(List.of(u), route)));
        }
      }
    }

    return moves;
  }

  /**
   * Calculates strategic bombing raid movement routes.
   *
   * @param attackMap Specifies the territories to be attacked.
   * @return The list of moves to perform.
   */
  public static List<MoveDescription> calculateBombingRoutes(
      final ProData proData,
      final GamePlayer player,
      final Map<Territory, ProTerritory> attackMap) {

    final GameState data = proData.getData();
    final GameMap map = data.getMap();

    final var moves = new ArrayList<MoveDescription>();

    // Loop through all territories to attack
    for (final Territory t : attackMap.keySet()) {

      // Loop through each unit that is attacking the current territory
      for (final Unit u : attackMap.get(t).getBombers()) {

        // Skip if unit is already in move to territory
        final Territory startTerritory = proData.getUnitTerritory(u);
        if (startTerritory == null || startTerritory.equals(t)) {
          continue;
        }

        // Determine route and add to move list
        if (Matches.unitIsAir().test(u)) {
          map.getRouteForUnit(
                  startTerritory,
                  t,
                  ProMatches.territoryCanMoveAirUnitsAndNoAa(data, player, true),
                  u,
                  player)
              .ifPresent(route -> moves.add(new MoveDescription(List.of(u), route)));
        }
      }
    }
    return moves;
  }

  /**
   * Moves the specified groups of units along the specified routes, possibly using the specified
   * transports.
   */
  public static void doMove(
      final ProData proData, final List<MoveDescription> moves, final IMoveDelegate moveDel) {
    final GameState data = proData.getData();

    // Group non-amphib units of the same type moving on the same route
    // TODO: #5499 Use MoveBatcher here - or ideally at the time the moves are being generated.
    mergeSameRouteMoves(moves);

    if (!proData.isSimulation()) {
      proData.getPlannedMoves().add(moves);
    }

    // Move units
    for (final MoveDescription proposedMove : moves) {
      if (!proData.isSimulation()) {
        proData.getPlannedMoves().remove(proposedMove);
      }
      final MoveDescription move = withoutUnitsOverStackingLimit(proData, proposedMove);
      if (move.getUnits().isEmpty()) {
        continue;
      }
      moveDel
          .performMove(move)
          .ifPresent(
              result ->
                  ProLogger.warn(
                      data.getSequence().getRound()
                          + "-"
                          + data.getSequence().getStep().getName()
                          + ": could not move "
                          + move.getUnits()
                          + " over "
                          + move.getRoute()
                          + " because: "
                          + result));
      if (!proData.isSimulation()) {
        AbstractAi.movePause();
      }
    }
  }

  /**
   * Merges non-amphib moves along the same route into one move. Air transports are never merged
   * with air-transportable units, since the move performer would pair them up as paratroopers.
   */
  @VisibleForTesting
  static void mergeSameRouteMoves(final List<MoveDescription> moves) {
    if (moves.stream().anyMatch(move -> !move.getUnitsToSeaTransports().isEmpty())) {
      return;
    }
    for (int i = 0; i < moves.size(); i++) {
      final Route r = moves.get(i).getRoute();
      for (int j = i + 1; j < moves.size(); j++) {
        final Route r2 = moves.get(j).getRoute();
        if (r.equals(r2) && canMerge(moves.get(i), moves.get(j))) {
          final var mergedUnits = new ArrayList<Unit>();
          mergedUnits.addAll(moves.get(j).getUnits());
          mergedUnits.addAll(moves.get(i).getUnits());
          moves.set(j, new MoveDescription(mergedUnits, r));
          moves.remove(i);
          i--;
          break;
        }
      }
    }
  }

  private static boolean canMerge(final MoveDescription a, final MoveDescription b) {
    if (!a.getAirTransportsDependents().isEmpty() || !b.getAirTransportsDependents().isEmpty()) {
      return false;
    }
    final Collection<Unit> all = new ArrayList<>(a.getUnits());
    all.addAll(b.getUnits());
    return !(all.stream().anyMatch(Matches.unitIsAirTransport())
        && all.stream().anyMatch(Matches.unitIsAirTransportable()));
  }

  /**
   * Drops units that the stacking limits would reject. The validator refuses the whole move when
   * any unit in it is over a limit, which would strand every other unit in the same merged move.
   */
  private static MoveDescription withoutUnitsOverStackingLimit(
      final ProData proData, final MoveDescription move) {
    if (!move.getUnitsToSeaTransports().isEmpty() || !move.getAirTransportsDependents().isEmpty()) {
      return move;
    }
    final Collection<Unit> overLimit =
        MoveValidator.getUnitsOverStackingLimit(
            move.getUnits(), move.getRoute(), proData.getPlayer());
    if (overLimit.isEmpty()) {
      return move;
    }
    ProLogger.info("Not moving " + overLimit + " over " + move.getRoute() + ": stacking limit");
    final List<Unit> allowed = new ArrayList<>(move.getUnits());
    allowed.removeAll(overLimit);
    return new MoveDescription(allowed, move.getRoute());
  }
}
