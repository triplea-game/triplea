package games.strategy.triplea.ai.pro;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.move.validation.AirMovementValidator;
import games.strategy.triplea.delegate.move.validation.MoveValidator;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import lombok.experimental.UtilityClass;
import org.triplea.java.collections.CollectionUtils;

/** Finds the carriers that can sail to where planes need a deck after a battle. */
@UtilityClass
class ProFollowingCarriers {
  private static final Predicate<Unit> SAILS_WITH_CARRIERS =
      Matches.unitIsSea().and(Matches.unitIsNotSeaTransport()).or(Matches.unitCanLandOnCarrier());

  /** Carriers of one zone with the warships and planes there, and the decks these leave free. */
  private record Fleet(List<Unit> units, int freeDecks) {}

  /**
   * The fewest fleets that have a deck for each of {@code planes} in {@code zone}, or none if the
   * carriers in reach can't take them all.
   *
   * @param moves Where each of my units that has no other task can go.
   */
  static List<Unit> find(
      final Territory zone,
      final Collection<Unit> planes,
      final Map<Unit, Set<Territory>> moves,
      final ProData proData) {
    final Set<Territory> homes =
        moves.keySet().stream()
            .filter(Matches.unitIsCarrier().and(carrier -> moves.get(carrier).contains(zone)))
            .map(proData::getUnitTerritory)
            .collect(Collectors.toSet());
    final List<Fleet> fleets = new ArrayList<>();
    for (final Territory home : homes) {
      fleets.add(findFleet(home, zone, planes, moves, proData.getPlayer()));
    }
    fleets.sort(Comparator.comparingInt(Fleet::freeDecks).reversed());
    final List<Unit> result = new ArrayList<>();
    int needed = AirMovementValidator.carrierCost(planes);
    for (final Fleet fleet : fleets) {
      if (needed <= 0 || fleet.freeDecks() <= 0) {
        break;
      }
      result.addAll(fleet.units());
      needed -= fleet.freeDecks();
    }
    return needed <= 0 ? result : new ArrayList<>();
  }

  private static Fleet findFleet(
      final Territory home,
      final Territory zone,
      final Collection<Unit> planes,
      final Map<Unit, Set<Territory>> moves,
      final GamePlayer player) {
    final List<Unit> units = new ArrayList<>();
    for (final Unit unit : home.getMatches(SAILS_WITH_CARRIERS.and(moves::containsKey))) {
      if (moves.get(unit).contains(zone)) {
        if (!planes.contains(unit)) {
          units.add(unit);
        }
      } else if (Matches.unitIsAir().test(unit)) {
        // It would lose its deck
        return new Fleet(List.of(), 0);
      }
    }
    final List<Unit> aboard = CollectionUtils.getMatches(units, Matches.unitIsAir());
    MoveValidator.carrierMustMoveWith(home, player)
        .forEach(
            (carrier, alliedPlanes) -> {
              if (units.contains(carrier)) {
                aboard.addAll(alliedPlanes);
              }
            });
    return new Fleet(
        units,
        AirMovementValidator.carrierCapacity(units, home)
            - AirMovementValidator.carrierCost(aboard));
  }
}
