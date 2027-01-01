package games.strategy.triplea.ai.pro;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.data.ProTerritory;
import games.strategy.triplea.ai.pro.data.ProTerritoryManager;
import games.strategy.triplea.ai.pro.util.ProMatches;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.ai.pro.util.ProUtils;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.move.validation.AirMovementValidator;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.triplea.java.collections.CollectionUtils;

/** Prices what planes risk where they land after an attack, before the enemy's next turn. */
class ProPlaneLandings {
  private final ProOddsCalculator calc;
  private final ProData proData;
  private final GameData data;
  private final GamePlayer player;
  private final List<Territory> places;
  private final Map<Territory, ProTerritory> enemyAttacks = new HashMap<>();
  private final List<GamePlayer> playersInOrder;

  /** Assumes that the enemy units in {@code attacked} are gone by the enemy's turn. */
  ProPlaneLandings(
      final ProOddsCalculator calc, final ProData proData, final List<Territory> attacked) {
    this.calc = calc;
    this.proData = proData;
    data = proData.getData();
    player = proData.getPlayer();
    playersInOrder = ProUtils.getOtherPlayersInTurnOrder(player);
    places =
        CollectionUtils.getMatches(
            data.getMap().getTerritories(),
            ProMatches.territoryCanLandAirUnits(player, false, attacked, List.of()));
    final ProTerritoryManager manager = new ProTerritoryManager(calc, proData);
    manager.populateEnemyAttackOptions(attacked, places);
    for (final Territory place : places) {
      final ProTerritory enemyAttack = manager.getEnemyAttackOptions().getMax(place);
      if (enemyAttack != null) {
        enemyAttacks.put(place, enemyAttack);
      }
    }
  }

  /**
   * The TUV that the enemy gains on its turn from the planes among {@code units}, which fought in
   * {@code battle}, if each lands where that is least. {@code movedAway} no longer defend where
   * they are now. Units that can leave before the enemy's turn count only where they hold the land.
   * Planes from a carrier that is still in reach cost nothing here.
   */
  double findLoss(
      final Collection<Unit> units, final Territory battle, final Collection<Unit> movedAway) {
    final List<Unit> planes = CollectionUtils.getMatches(units, Matches.unitIsAir());
    final boolean isCarrierInBattle = units.stream().anyMatch(Matches.unitIsCarrier());
    final Map<List<Object>, List<Unit>> groups = new HashMap<>();
    for (final Unit plane : planes) {
      final Territory from = proData.getUnitTerritory(plane);
      if (!from.isWater()
          || (!isCarrierInBattle && !canReturnToCarrier(plane, battle, from, movedAway))) {
        groups
            .computeIfAbsent(
                List.of(from, plane.getType(), plane.getMovementLeft()), k -> new ArrayList<>())
            .add(plane);
      }
    }
    final Set<Unit> gone = new HashSet<>(movedAway);
    gone.addAll(planes);
    final Map<Territory, List<Unit>> landed = new HashMap<>();
    double totalLoss = 0;
    for (final List<Unit> group : groups.values()) {
      double leastLoss = Double.POSITIVE_INFINITY;
      Territory safest = null;
      for (final Territory place : findPlaces(group.get(0), battle)) {
        final List<Unit> there = landed.getOrDefault(place, List.of());
        final double loss =
            findEnemyGain(place, there, group, gone) - findEnemyGain(place, there, List.of(), gone);
        if (loss < leastLoss) {
          leastLoss = loss;
          safest = place;
        }
        if (loss <= 0) {
          break;
        }
      }
      if (safest != null) {
        landed.computeIfAbsent(safest, k -> new ArrayList<>()).addAll(group);
        totalLoss += Math.max(0, leastLoss);
      }
    }
    return totalLoss;
  }

  /**
   * Whether the carriers among {@code units}, which fight in {@code battle}, have room for each
   * plane that can reach neither land nor its own carrier. {@code movedAway} as in {@link
   * #findLoss}.
   */
  boolean canAllLand(
      final Collection<Unit> units, final Territory battle, final Collection<Unit> movedAway) {
    final List<Unit> needingDeck =
        CollectionUtils.getMatches(
            units,
            Matches.unitCanLandOnCarrier()
                .and(
                    plane ->
                        !canReturnToCarrier(
                                plane, battle, proData.getUnitTerritory(plane), movedAway)
                            && !hasLandInReach(plane, battle)));
    return AirMovementValidator.carrierCost(needingDeck)
        <= AirMovementValidator.carrierCapacity(units, battle);
  }

  private boolean canReturnToCarrier(
      final Unit plane,
      final Territory battle,
      final Territory home,
      final Collection<Unit> movedAway) {
    return home.anyUnitsMatch(Matches.unitIsCarrier().and(unit -> !movedAway.contains(unit)))
        && (home.equals(battle) || findTerritoriesInReach(plane, battle).contains(home));
  }

  boolean hasLandInReach(final Unit plane, final Territory battle) {
    return !findPlaces(plane, battle).isEmpty();
  }

  private List<Territory> findPlaces(final Unit plane, final Territory battle) {
    return CollectionUtils.getMatches(places, findTerritoriesInReach(plane, battle)::contains);
  }

  private Set<Territory> findTerritoriesInReach(final Unit plane, final Territory battle) {
    final int left =
        plane.getMovementLeft().intValue()
            - data.getMap()
                .getDistanceIgnoreEndForCondition(
                    proData.getUnitTerritory(plane),
                    battle,
                    ProMatches.territoryCanMoveAirUnitsAndNoAa(data, player, true));
    return data.getMap()
        .getNeighbors(
            battle,
            Math.max(0, left),
            ProMatches.territoryCanMoveAirUnitsAndNoAa(data, player, false));
  }

  private double findEnemyGain(
      final Territory place,
      final List<Unit> landed,
      final List<Unit> landing,
      final Collection<Unit> gone) {
    final ProTerritory enemyAttack = enemyAttacks.get(place);
    if (enemyAttack == null) {
      return 0;
    }
    final List<Unit> defenders = place.getMatches(Matches.isUnitAllied(player));
    defenders.removeAll(gone);
    final List<Unit> ableToLeave =
        CollectionUtils.getMatches(defenders, unit -> canLeaveBefore(enemyAttack, unit));
    defenders.addAll(landed);
    defenders.addAll(landing);
    final double gain = findEnemyGain(place, enemyAttack, defenders);
    if (gain <= 0 || ableToLeave.isEmpty()) {
      return gain;
    }
    defenders.removeAll(ableToLeave);
    return findEnemyGain(place, enemyAttack, defenders);
  }

  /** Whether {@code unit} is an idle plane of mine, or its owner moves before the attackers do. */
  private boolean canLeaveBefore(final ProTerritory enemyAttack, final Unit unit) {
    return unit.isOwnedBy(player)
        ? Matches.unitIsAir().test(unit)
        : Stream.concat(
                enemyAttack.getMaxUnits().stream(), enemyAttack.getMaxAmphibUnits().stream())
            .map(Unit::getOwner)
            .distinct()
            .allMatch(enemy -> ProUtils.isPlayersTurnFirst(playersInOrder, unit.getOwner(), enemy));
  }

  private double findEnemyGain(
      final Territory place, final ProTerritory enemyAttack, final List<Unit> defenders) {
    final Set<Unit> attackers = new HashSet<>(enemyAttack.getMaxUnits());
    attackers.addAll(enemyAttack.getMaxAmphibUnits());
    return Math.max(
        0,
        calc.calculateBattleResults(
                proData, place, attackers, defenders, enemyAttack.getMaxBombardUnits())
            .getTuvSwing());
  }
}
