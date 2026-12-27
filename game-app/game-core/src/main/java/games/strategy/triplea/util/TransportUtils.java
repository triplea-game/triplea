package games.strategy.triplea.util;

import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.attachments.UnitAttachment;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.TransportTracker;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.triplea.java.collections.CollectionUtils;
import org.triplea.java.collections.IntegerMap;

/** Utilities for loading/unloading various types of transports. */
public final class TransportUtils {
  private TransportUtils() {}

  /** Returns a map of unit -> transport. */
  public static Map<Unit, Unit> mapTransports(
      final Route route, final Collection<Unit> units, final Collection<Unit> transportsToLoad) {
    if (route.isSeaLoad()) {
      return mapTransportsToLoad(units, transportsToLoad);
    }
    if (route.isSeaUnload()) {
      return mapTransportsAlreadyLoaded(units, route.getStart().getUnits());
    }
    return mapTransportsAlreadyLoaded(units, units);
  }

  /** Returns a map of paratrooper -> air transport, if paratrooper rules are in effect. */
  public static Map<Unit, Unit> mapParatroopers(final Collection<Unit> units) {
    final Collection<Unit> airTransports =
        CollectionUtils.getMatches(units, Matches.unitIsAirTransport());
    final Collection<Unit> paratroops =
        CollectionUtils.getMatches(units, Matches.unitIsAirTransportable());
    if (!airTransports.isEmpty() && !paratroops.isEmpty()) {
      return mapTransportsToLoad(paratroops, airTransports);
    }
    return Map.of();
  }

  /** Returns a map of unit -> transport. Tries to load units evenly across all transports. */
  public static Map<Unit, Unit> mapTransportsToLoad(
      final Collection<Unit> units, final Collection<Unit> transports) {
    final Map<Unit, Unit> mapping = new HashMap<>();
    addTransportsToLoad(units, transports, mapping);
    return mapping;
  }

  /**
   * Like {@link #mapTransportsToLoad}, but adds to a map of unit -> transport. Units that are in it
   * already stay on their transport and take up room there.
   */
  public static void addTransportsToLoad(
      final Collection<Unit> units,
      final Collection<Unit> transports,
      final Map<Unit, Unit> mapping) {

    List<Unit> canBeTransported =
        CollectionUtils.getMatches(
            units, Matches.unitCanBeTransported().and(unit -> !mapping.containsKey(unit)));
    canBeTransported = sortByTransportCostDescending(canBeTransported);
    List<Unit> canTransport = CollectionUtils.getMatches(transports, Matches.unitCanTransport());
    canTransport = sortByTransportCapacityDescendingThenMovesDescending(canTransport);

    // Add units to transports evenly
    final IntegerMap<Unit> addedLoad = new IntegerMap<>();
    mapping.forEach(
        (unit, transport) -> addedLoad.add(transport, unit.getUnitAttachment().getTransportCost()));
    for (final Unit unit : canBeTransported) {
      final Optional<Unit> transport =
          loadUnitIntoFirstAvailableTransport(unit, canTransport, mapping, addedLoad);

      // Move loaded transport to end of list
      if (transport.isPresent()) {
        canTransport.remove(transport.get());
        canTransport.add(transport.get());
      }
    }
  }

  /**
   * Returns a map of unit -> transport. Tries load max units into each transport before moving to
   * next.
   */
  public static Map<Unit, Unit> mapTransportsToLoadUsingMinTransports(
      final Collection<Unit> units, final Collection<Unit> transports) {

    List<Unit> canBeTransported = CollectionUtils.getMatches(units, Matches.unitCanBeTransported());
    canBeTransported = sortByTransportCostDescending(canBeTransported);
    List<Unit> canTransport = CollectionUtils.getMatches(transports, Matches.unitCanTransport());
    canTransport = sortByTransportCapacityDescendingThenMovesDescending(canTransport);

    final Map<Unit, Unit> mapping = new HashMap<>();
    Optional<Unit> finalTransport = Optional.empty();
    for (final Unit currentTransport : canTransport) {

      // Check if remaining units can all be loaded into 1 transport
      final int capacity = TransportTracker.getAvailableCapacity(currentTransport);
      final int remainingCost = getTransportCost(canBeTransported);
      if (remainingCost <= capacity) {
        if (finalTransport.isEmpty()
            || capacity < TransportTracker.getAvailableCapacity(finalTransport.get())) {
          finalTransport = Optional.of(currentTransport);
        }
        // Check all transports for the one with the least remaining capacity that can fit all units
        continue;
      }

      // Check if we've found the final transport to load remaining units
      if (finalTransport.isPresent()) {
        break;
      }

      loadMaxUnits(currentTransport, canBeTransported, mapping);
    }

    // Load remaining units in final transport
    if (finalTransport.isPresent()) {
      loadMaxUnits(finalTransport.get(), canBeTransported, mapping);
    }

    return mapping;
  }

  /** Returns a map of unit -> transport. Unit must already be loaded in the transport. */
  public static Map<Unit, Unit> mapTransportsAlreadyLoaded(
      final Collection<Unit> units, final Collection<Unit> transports) {

    final Collection<Unit> canBeTransported =
        CollectionUtils.getMatches(units, Matches.unitCanBeTransported());
    final Collection<Unit> canTransport =
        CollectionUtils.getMatches(transports, Matches.unitCanTransport());

    final Map<Unit, Unit> mapping = new HashMap<>();
    for (final Unit currentTransported : canBeTransported) {
      final Unit transport = currentTransported.getTransportedBy();

      // Already being transported, make sure it is in transports
      if (transport == null || !canTransport.contains(transport)) {
        continue;
      }

      mapping.put(currentTransported, transport);
    }
    return mapping;
  }

  /**
   * Returns the transports to unload. Can swap units with equivalent state in order to minimize
   * transports used to unload. Units exceeding what the transports carry are ignored, eg: when
   * selected units are on a transport that can't unload, so isn't in {@code transports}.
   */
  public static Set<Unit> findMinTransportsToUnload(
      final Collection<Unit> units, final Collection<Unit> transports) {
    final Set<Unit> result = new HashSet<>();
    Map<Unit, List<Unit>> unitToPotentialTransports =
        findTransportsThatUnitsCouldUnloadFrom(units, transports);
    while (!unitToPotentialTransports.isEmpty()) {
      unitToPotentialTransports = sortByTransportOptionsAscending(unitToPotentialTransports);
      final Unit currentUnit = CollectionUtils.getAny(unitToPotentialTransports.keySet());
      final Unit selectedTransport =
          findOptimalTransportToUnloadFrom(currentUnit, unitToPotentialTransports);
      removeTransportAndLoadedUnits(selectedTransport, unitToPotentialTransports);
      result.add(selectedTransport);
    }
    return result;
  }

  /**
   * Returns the subset of {@code units} that can be transported by any air transport in {@code
   * transports}.
   */
  public static List<Unit> findUnitsToLoadOnAirTransports(
      final Collection<Unit> units, final Collection<Unit> transports) {

    final Collection<Unit> airTransports =
        CollectionUtils.getMatches(transports, Matches.unitIsAirTransport());
    List<Unit> canBeTransported = CollectionUtils.getMatches(units, Matches.unitCanBeTransported());
    canBeTransported = sortByTransportCostDescending(canBeTransported);

    // Define the max of all units that could be loaded
    final List<Unit> totalLoad = new ArrayList<>();

    // Get a list of the unit categories
    final Collection<UnitCategory> unitTypes =
        UnitSeparator.categorize(
            canBeTransported,
            UnitSeparator.SeparatorCategories.builder().transportCost(true).build());
    final Collection<UnitCategory> transportTypes = UnitSeparator.categorize(airTransports);
    for (final UnitCategory unitType : unitTypes) {
      final int transportCost = unitType.getTransportCost();
      for (final UnitCategory transportType : transportTypes) {
        final int transportCapacity = transportType.getUnitAttachment().getTransportCapacity();
        if (transportCost > 0 && transportCapacity >= transportCost) {
          final int transportCount =
              CollectionUtils.countMatches(
                  airTransports, Matches.unitIsOfType(transportType.getType()));
          final int ttlTransportCapacity = transportCount * (transportCapacity / transportCost);
          totalLoad.addAll(
              CollectionUtils.getNMatches(
                  canBeTransported,
                  ttlTransportCapacity,
                  Matches.unitIsOfType(unitType.getType())));
        }
      }
    }
    return totalLoad;
  }

  public static int getTransportCost(final Collection<Unit> units) {
    if (units == null) {
      return 0;
    }
    return units.stream()
        .map(Unit::getUnitAttachment)
        .mapToInt(UnitAttachment::getTransportCost)
        .sum();
  }

  private static List<Unit> sortByTransportCapacityDescendingThenMovesDescending(
      final Collection<Unit> transports) {
    final List<Unit> canTransport = new ArrayList<>(transports);
    canTransport.sort(
        Comparator.comparing(TransportTracker::hasTransportUnloadedInPreviousPhase)
            .thenComparingInt(TransportTracker::getAvailableCapacity)
            .thenComparing(Comparator.comparing(Unit::getMovementLeft).reversed()));
    return canTransport;
  }

  /** Creates a new list with the units sorted descending by transport cost. */
  public static List<Unit> sortByTransportCostDescending(final Collection<Unit> units) {
    final List<Unit> canBeTransported = new ArrayList<>(units);
    canBeTransported.sort(
        Comparator.comparing(
            Unit::getUnitAttachment,
            Comparator.comparing(UnitAttachment::getTransportCost).reversed()));
    return canBeTransported;
  }

  private static Optional<Unit> loadUnitIntoFirstAvailableTransport(
      final Unit unit,
      final List<Unit> canTransport,
      final Map<Unit, Unit> mapping,
      final IntegerMap<Unit> addedLoad) {
    final int cost = unit.getUnitAttachment().getTransportCost();
    for (final Unit transport : canTransport) {
      final int capacity =
          TransportTracker.getAvailableCapacity(transport) - addedLoad.getInt(transport);
      if (capacity >= cost) {
        addedLoad.add(transport, cost);
        mapping.put(unit, transport);
        return Optional.of(transport);
      }
    }
    return Optional.empty();
  }

  private static void loadMaxUnits(
      final Unit transport, final List<Unit> canBeTransported, final Map<Unit, Unit> mapping) {
    int capacity = TransportTracker.getAvailableCapacity(transport);
    for (final Iterator<Unit> it = canBeTransported.iterator(); it.hasNext(); ) {
      final Unit unit = it.next();
      final int cost = unit.getUnitAttachment().getTransportCost();
      if (capacity >= cost) {
        capacity -= cost;
        mapping.put(unit, transport);
        it.remove();
      }
    }
  }

  private static Map<Unit, List<Unit>> findTransportsThatUnitsCouldUnloadFrom(
      final Collection<Unit> units, final Collection<Unit> transports) {
    final List<Unit> canBeTransported =
        CollectionUtils.getMatches(units, Matches.unitCanBeTransported());
    final List<Unit> canTransport =
        CollectionUtils.getMatches(transports, Matches.unitCanTransport());
    final Map<Unit, List<Unit>> result = new LinkedHashMap<>();
    for (final Unit unit : canBeTransported) {
      final List<Unit> transportOptions = new ArrayList<>();
      for (final Unit transport : canTransport) {
        if (findEquivalentUnit(unit, transport.getTransporting()).isPresent()) {
          transportOptions.add(transport);
        }
      }
      if (!transportOptions.isEmpty()) {
        result.put(unit, transportOptions);
      }
    }
    return result;
  }

  private static Map<Unit, List<Unit>> sortByTransportOptionsAscending(
      final Map<Unit, List<Unit>> unitToPotentialTransports) {
    return unitToPotentialTransports.entrySet().stream()
        .sorted(Entry.comparingByValue(Comparator.comparing(List::size)))
        .collect(
            Collectors.toMap(
                Entry::getKey,
                Entry::getValue,
                (o1, o2) -> {
                  throw new IllegalStateException(
                      "unitToPotentialTransports contains duplicate keys");
                },
                LinkedHashMap::new));
  }

  private static Unit findOptimalTransportToUnloadFrom(
      final Unit unit, final Map<Unit, List<Unit>> unitToPotentialTransports) {
    double minAverageTransportOptions = Integer.MAX_VALUE;
    Unit selectedTransport = unitToPotentialTransports.get(unit).get(0);
    for (final Unit transport : unitToPotentialTransports.get(unit)) {
      int transportOptions = 0;
      for (final Unit loadedUnit : transport.getTransporting()) {
        final Optional<Unit> equivalentUnit =
            findEquivalentUnit(loadedUnit, unitToPotentialTransports.keySet());
        if (equivalentUnit.isPresent()) {
          transportOptions += unitToPotentialTransports.get(equivalentUnit.get()).size();
        } else {
          transportOptions = Integer.MAX_VALUE;
          break;
        }
      }
      final double averageTransportOptions =
          (double) transportOptions / transport.getTransporting().size();
      if (averageTransportOptions < minAverageTransportOptions) {
        minAverageTransportOptions = averageTransportOptions;
        selectedTransport = transport;
      }
    }
    return selectedTransport;
  }

  private static void removeTransportAndLoadedUnits(
      final Unit transport, final Map<Unit, List<Unit>> unitToPotentialTransports) {
    for (final Unit loadedUnit : transport.getTransporting()) {
      final Optional<Unit> equivalentUnit =
          findEquivalentUnit(loadedUnit, unitToPotentialTransports.keySet());
      equivalentUnit.ifPresent(unitToPotentialTransports::remove);
    }
    unitToPotentialTransports.values().forEach(t -> t.remove(transport));
    unitToPotentialTransports.values().removeIf(List::isEmpty);
  }

  private static Optional<Unit> findEquivalentUnit(final Unit unit, final Collection<Unit> units) {
    return units.stream().filter(unit::isEquivalent).findAny();
  }

  /**
   * Returns a collection of units with some substituted with equivalent ones to allow unloading.
   *
   * <p>If the route isn't an unload or no substitutions were made, the returned collection will
   * have the same content as the input parameter. Units that can't be unloaded for which no
   * substitutes could be found will remain in the returned collection.
   *
   * @param route The route of the move.
   * @param units The units being moved.
   * @return A collection of units with possible substitutions.
   */
  public static Collection<Unit> chooseEquivalentUnitsToUnload(
      final Route route, final Collection<Unit> units) {
    if (!route.isSeaUnload() || units.stream().noneMatch(Matches.unitIsLand())) {
      return new ArrayList<>(units);
    }
    final List<Unit> updatedUnits = new ArrayList<>(units);
    // Loop by index, so we can replace entries within the loop.
    for (int i = 0; i < updatedUnits.size(); i++) {
      final Unit origUnit = updatedUnits.get(i);
      if (!canUnload(origUnit, route.getEnd())) {
        final int unitIndex = i;
        // Can't unload the unit - find an equivalent one that can be unloaded
        // and that's not in our current list of units. Note: This takes into
        // account previous replacements.
        route.getStart().getUnits().stream()
            .filter(u -> u.isEquivalent(origUnit))
            .filter(Predicate.not(updatedUnits::contains))
            .filter(u -> canUnload(u, route.getEnd()))
            // Replace the orig unit with the equivalent one.
            .findAny()
            .ifPresent(u -> updatedUnits.set(unitIndex, u));
      }
    }
    return updatedUnits;
  }

  private static boolean canUnload(final Unit unit, final Territory territory) {
    final Unit transport = unit.getTransportedBy();
    return transport != null && !Matches.transportCannotUnload(territory).test(transport);
  }
}
