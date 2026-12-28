package games.strategy.triplea.ai.pro.util;

import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.BiFunction;
import lombok.experimental.UtilityClass;

/**
 * Plans which waiting land units each empty transport fetches and where it takes them, looking past
 * the current turn.
 *
 * <p>Every trip is scored by what its cargo gains per turn until the transport is back for the next
 * load, and the best trip is taken first. A shuttle over one leg of a chain so competes fairly with
 * a voyage to the front. It claims its cargo, so two transports never sail for the same units.
 */
@UtilityClass
public class ProTransportPlanner {

  /** An empty transport, where it is, and how far it sails in a turn. */
  public record Ship(Unit transport, Territory zone, int movesPerTurn) {}

  /**
   * Land units waiting on a coast.
   *
   * @param value What a unit is worth where it stands, on the scale of {@link Landing#value}.
   * @param turnsUntilReady 1 for units placed at the end of this turn, 0 for units on the board.
   */
  public record Pile(
      Territory land,
      Collection<Territory> loadZones,
      List<Unit> units,
      double value,
      int turnsUntilReady) {}

  /** A coast worth reinforcing, and the zones a transport can safely unload from. */
  public record Landing(Territory land, Collection<Territory> unloadZones, double value) {}

  /** One transport's trip. {@code turns} counts the turn that ends with the cargo ashore. */
  public record Trip(
      Ship ship,
      Pile pile,
      Territory loadZone,
      List<Unit> cargo,
      Landing landing,
      Territory unloadZone,
      int turns,
      double score) {}

  private record Leg(Territory loadZone, Territory unloadZone, int steps, int stepsBack) {}

  /**
   * Assigns trips, best first, until no transport can improve any waiting unit's position within
   * {@code maxTurns}.
   *
   * @param seaDistance Steps between two sea zones; empty if there is no route.
   */
  public static List<Trip> plan(
      final Collection<Ship> ships,
      final Collection<Pile> piles,
      final Collection<Landing> landings,
      final BiFunction<Territory, Territory, OptionalInt> seaDistance,
      final int maxTurns) {
    final List<Trip> trips = new ArrayList<>();
    final List<Ship> free = new ArrayList<>(ships);
    final Set<Unit> claimed = new HashSet<>();
    final Map<Ship, List<Trip>> options = new HashMap<>();
    for (final Ship ship : free) {
      options.put(ship, findTrips(ship, piles, landings, seaDistance, maxTurns, claimed));
    }
    while (!free.isEmpty()) {
      final Optional<Trip> best =
          free.stream()
              .flatMap(ship -> options.get(ship).stream().limit(1))
              .max(Comparator.comparingDouble(Trip::score));
      if (best.isEmpty()) {
        break;
      }
      final Trip trip = best.get();
      trips.add(trip);
      free.remove(trip.ship());
      claimed.addAll(trip.cargo());
      for (final Ship ship : free) {
        if (options.get(ship).stream().limit(1).anyMatch(t -> t.pile().equals(trip.pile()))) {
          options.put(ship, findTrips(ship, piles, landings, seaDistance, maxTurns, claimed));
        }
      }
    }
    return trips;
  }

  /** The ship's trips, best first. */
  private static List<Trip> findTrips(
      final Ship ship,
      final Collection<Pile> piles,
      final Collection<Landing> landings,
      final BiFunction<Territory, Territory, OptionalInt> seaDistance,
      final int maxTurns,
      final Set<Unit> claimed) {
    final List<Trip> trips = new ArrayList<>();
    if (ship.movesPerTurn() <= 0) {
      return trips;
    }
    for (final Pile pile : piles) {
      final List<Unit> waiting = new ArrayList<>(pile.units());
      waiting.removeAll(claimed);
      final List<Unit> cargo =
          ProTransportUtils.selectUnitsToTransportFromList(ship.transport(), waiting);
      if (cargo.isEmpty()) {
        continue;
      }
      final int load = ProTransportUtils.findUnitsTransportCost(cargo);
      for (final Landing landing : landings) {
        final double gain = landing.value() - pile.value();
        if (gain <= 0) {
          continue;
        }
        findShortestLeg(ship, pile, landing, seaDistance)
            .ifPresent(
                leg -> {
                  final int turns =
                      Math.max(
                          1 + pile.turnsUntilReady(),
                          Math.ceilDiv(leg.steps(), ship.movesPerTurn()));
                  final int roundTripTurns =
                      Math.ceilDiv(leg.steps() + leg.stepsBack(), ship.movesPerTurn());
                  if (turns <= maxTurns) {
                    trips.add(
                        new Trip(
                            ship,
                            pile,
                            leg.loadZone(),
                            cargo,
                            landing,
                            leg.unloadZone(),
                            turns,
                            gain * load / Math.max(turns, roundTripTurns)));
                  }
                });
      }
    }
    trips.sort(Comparator.comparingDouble(Trip::score).reversed());
    return trips;
  }

  private static Optional<Leg> findShortestLeg(
      final Ship ship,
      final Pile pile,
      final Landing landing,
      final BiFunction<Territory, Territory, OptionalInt> seaDistance) {
    Leg best = null;
    for (final Territory loadZone : pile.loadZones()) {
      final OptionalInt toCargo = seaDistance.apply(ship.zone(), loadZone);
      if (toCargo.isEmpty()) {
        continue;
      }
      for (final Territory unloadZone : landing.unloadZones()) {
        final OptionalInt toLanding = seaDistance.apply(loadZone, unloadZone);
        if (toLanding.isEmpty()) {
          continue;
        }
        final int steps = toCargo.getAsInt() + toLanding.getAsInt();
        if (best == null || steps < best.steps()) {
          best = new Leg(loadZone, unloadZone, steps, toLanding.getAsInt());
        }
      }
    }
    return Optional.ofNullable(best);
  }
}
