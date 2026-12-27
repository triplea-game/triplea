package games.strategy.triplea.planner;

import com.google.common.collect.HashMultimap;
import com.google.common.collect.SetMultimap;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.UndoableMove;
import games.strategy.triplea.delegate.data.MustMoveWithDetails;
import games.strategy.triplea.delegate.move.validation.MoveValidator;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.util.TransportUtils;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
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
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.triplea.java.Interruptibles;
import org.triplea.java.collections.CollectionUtils;

/**
 * Makes planned moves on the board, with the same calls to the host as a move made on the map. The
 * plan is the one from the start of the move phase: what was already done follows from the moves
 * made since, so undoing one brings it back.
 */
@AllArgsConstructor
@Slf4j
public class TurnPlanMover {
  private static final int MILLIS_BETWEEN_BOARD_CHECKS = 20;
  private static final int MAX_BOARD_CHECKS = 500;

  private final GameData gameData;
  private final IMoveDelegate moveDelegate;

  /**
   * Makes this turn's part of one planned move. Does nothing if not all its units are at the start,
   * or if this turn is too early for it.
   *
   * @return Why it was refused, if it was. Units that got separated can be refused separately.
   */
  public Map<PlannedMove, String> makeMove(final TurnPlan plan, final UUID move) {
    return makeMoves(plan, (trip, movesMade) -> trip.move().id().equals(move));
  }

  /**
   * Makes this turn's part of each planned move, in the order of the plan. Units that went into a
   * fight in this phase stay for it.
   *
   * @return Why moves were refused.
   */
  public Map<PlannedMove, String> makeAllMoves(final TurnPlan plan) {
    return makeMoves(plan, (trip, movesMade) -> !isLeavingFight(trip.move(), movesMade));
  }

  private interface TripFilter {
    boolean test(PlannedTrip trip, List<Leg> movesMade);
  }

  private Map<PlannedMove, String> makeMoves(final TurnPlan plan, final TripFilter filter) {
    final Map<PlannedMove, String> refusals = new LinkedHashMap<>();
    // A move that is neither refused nor made, eg: the player shies away from AA fire, must not
    // come up again.
    final SetMultimap<UUID, UUID> triedUnitsByMove = HashMultimap.create();
    while (true) {
      final List<Leg> movesMade = toLegs(moveDelegate.getMovesMade());
      waitForBoard(movesMade);
      final Map<UUID, String> locations = getLocations(gameData, movesMade);
      final Optional<PlannedTrip> next =
          getTripsLeft(gameData, plan, movesMade).stream()
              .filter(trip -> canStart(trip, locations))
              .filter(
                  trip ->
                      Collections.disjoint(
                          triedUnitsByMove.get(trip.move().id()), trip.move().units()))
              .filter(trip -> filter.test(trip, movesMade))
              .findFirst();
      if (next.isEmpty()) {
        return refusals;
      }
      final PlannedMove move = next.get().move();
      triedUnitsByMove.putAll(move.id(), move.units());
      moveDelegate
          .performMove(describe(next.get(), plan))
          .ifPresent(refusal -> refusals.put(move, refusal));
    }
  }

  /**
   * Waits until the board shows the last move. A network client can hear that a move was made
   * before it hears what that changed. From the old board it would ask for a next move that the
   * host refuses, eg: onto a transport that isn't there yet.
   */
  private void waitForBoard(final List<Leg> movesMade) {
    if (movesMade.isEmpty()) {
      return;
    }
    final Leg last = movesMade.getLast();
    for (int tries = 0; tries < MAX_BOARD_CHECKS; tries++) {
      final Map<UUID, String> locations = getLocations(gameData, List.of());
      final boolean hasLeft =
          last.units().stream().map(locations::get).noneMatch(last.start()::equals);
      if (hasLeft || !Interruptibles.sleep(MILLIS_BETWEEN_BOARD_CHECKS)) {
        return;
      }
    }
    log.warn("The board still doesn't show the move from {} to {}", last.start(), last.end());
  }

  /** Returns what is left of the plan, given the moves made in this phase. */
  static List<PlannedTrip> getTripsLeft(
      final GameData gameData, final TurnPlan plan, final List<Leg> movesMade) {
    try (GameData.Unlocker ignored = gameData.acquireReadLock()) {
      return TripEstimator.estimate(
          plan.afterMoving(movesMade).keepReachable(getLocations(gameData, movesMade)),
          new GameMovementPoints(
              gameData.getMap(),
              gameData.getUnits(),
              gameData.getRelationshipTracker(),
              gameData.getProperties()));
    }
  }

  /**
   * Returns the territory of each unit. A network client can hear that a move was made before it
   * hears what that changed, so the moves are applied to units that still seem to be at the start.
   */
  static Map<UUID, String> getLocations(final GameData gameData, final List<Leg> movesMade) {
    final Map<UUID, String> locations = new HashMap<>();
    try (GameData.Unlocker ignored = gameData.acquireReadLock()) {
      for (final Territory territory : gameData.getMap().getTerritories()) {
        for (final Unit unit : territory.getUnits()) {
          locations.put(unit.getId(), territory.getName());
        }
      }
    }
    for (final Leg leg : movesMade) {
      for (final UUID unit : leg.units()) {
        locations.replace(unit, leg.start(), leg.end());
      }
    }
    return locations;
  }

  /** Whether the units are at the start with movement left, and what they load onto is there. */
  static boolean canStart(final PlannedTrip trip, final Map<UUID, String> locations) {
    return trip.legThisTurn().isPresent()
        && areAt(trip.move().start(), trip.move().units(), locations)
        && areAt(trip.move().end(), trip.transports(), locations);
  }

  private static boolean areAt(
      final String territory, final Set<UUID> units, final Map<UUID, String> locations) {
    return units.stream().map(locations::get).allMatch(territory::equals);
  }

  /**
   * Landing troops is not leaving the fight: a sea battle comes before the landing. Troops that
   * were loaded didn't come for a fight at sea.
   */
  private boolean isLeavingFight(final PlannedMove move, final List<Leg> movesMade) {
    try (GameData.Unlocker ignored = gameData.acquireReadLock()) {
      if (GameStep.isNonCombatMoveStepName(gameData.getSequence().getStep().getName())) {
        return false;
      }
      final Territory start = gameData.getMap().getTerritoryOrThrow(move.start());
      final Set<UUID> fighters =
          toUnits(move.units()).stream()
              .filter(unit -> !start.isWater() || !Matches.unitIsLand().test(unit))
              .map(Unit::getId)
              .collect(Collectors.toSet());
      final boolean arrivedThisPhase =
          movesMade.stream()
              .anyMatch(
                  leg ->
                      leg.end().equals(move.start())
                          && !Collections.disjoint(leg.units(), fighters));
      final Territory end = gameData.getMap().getTerritoryOrThrow(move.end());
      final boolean isLanding = start.isWater() && !end.isWater();
      return arrivedThisPhase
          && !isLanding
          && start.anyUnitsMatch(
              Matches.enemyUnit(gameData.getUnits().get(anyOf(move.units())).getOwner()));
    }
  }

  private MoveDescription describe(final PlannedTrip trip, final TurnPlan plan) {
    final Leg leg = trip.legThisTurn().orElseThrow();
    try (GameData.Unlocker ignored = gameData.acquireReadLock()) {
      final Route route =
          new Route(leg.route().stream().map(gameData.getMap()::getTerritoryOrThrow).toList());
      final Set<Unit> units = new HashSet<>(toUnits(leg.units()));
      final MustMoveWithDetails cargo =
          MoveValidator.getMustMoveWith(
              route.getStart(), Map.of(), CollectionUtils.getAny(units).getOwner());
      units.addAll(
          units.stream().flatMap(unit -> cargo.getMustMoveWithForUnit(unit).stream()).toList());
      final boolean isLoading = route.isSeaLoad() && units.stream().anyMatch(Matches.unitIsLand());
      return new MoveDescription(
          units, route, isLoading ? mapTransportsToLoad(units, plan, route.getEnd()) : Map.of());
    }
  }

  /**
   * Returns a map of unit -> transport. Units go onto a transport that they will sail on with,
   * according to the plan. The others take one that stays, if it has room.
   */
  private Map<Unit, Unit> mapTransportsToLoad(
      final Collection<Unit> units, final TurnPlan plan, final Territory seaZone) {
    final Predicate<Unit> isOwnTransport =
        Matches.unitIsSeaTransport()
            .and(Matches.unitIsOwnedBy(CollectionUtils.getAny(units).getOwner()));
    final List<Unit> transports = seaZone.getMatches(isOwnTransport);
    final List<Unit> stayingTransports = new ArrayList<>(transports);
    final Map<Unit, Unit> transportsByUnit = new HashMap<>();
    for (final PlannedMove move : plan.moves()) {
      if (move.start().equals(seaZone.getName())) {
        final Predicate<Unit> isInMove = unit -> move.units().contains(unit.getId());
        TransportUtils.addTransportsToLoad(
            CollectionUtils.getMatches(units, isInMove),
            CollectionUtils.getMatches(transports, isInMove),
            transportsByUnit);
        stayingTransports.removeIf(isInMove);
      }
    }
    TransportUtils.addTransportsToLoad(units, stayingTransports, transportsByUnit);
    TransportUtils.addTransportsToLoad(units, transports, transportsByUnit);
    return transportsByUnit;
  }

  private List<Unit> toUnits(final Collection<UUID> ids) {
    return ids.stream().map(gameData.getUnits()::get).toList();
  }

  private static UUID anyOf(final Set<UUID> units) {
    return units.iterator().next();
  }

  static List<Leg> toLegs(final List<UndoableMove> moves) {
    final List<Leg> legs = new ArrayList<>();
    for (final UndoableMove move : moves) {
      legs.add(
          new Leg(
              move.getUnits().stream().map(Unit::getId).collect(Collectors.toSet()),
              move.getRoute().getAllTerritories().stream().map(Territory::getName).toList()));
    }
    return legs;
  }
}
