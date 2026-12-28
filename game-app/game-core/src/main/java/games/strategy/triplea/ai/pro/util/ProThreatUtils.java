package games.strategy.triplea.ai.pro.util;

import games.strategy.engine.data.GameMap;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.attachments.UnitAttachment;
import games.strategy.triplea.delegate.Matches;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;
import lombok.experimental.UtilityClass;

/**
 * What killing enemy units is worth beyond their cost: the defenders my side no longer needs next
 * turn in every place they could have attacked, and the turns it takes to bring up replacements.
 */
@UtilityClass
public final class ProThreatUtils {
  /** Factories and capitals must be held against everything that can reach them. */
  private static final double MUST_HOLD_WEIGHT = 1;

  /** Other land can be lost and retaken, so a threat to it ties down fewer defenders. */
  private static final double TRADED_LAND_WEIGHT = 0.25;

  private static final double FLEET_WEIGHT = 0.5;

  /** A target behind my front line can only be hit once the line is broken. */
  private static final double SHIELDED_FACTOR = 0.5;

  private static final double COST_SHARE_PER_TURN_FROM_FACTORY = 0.1;
  private static final int MAX_TURNS_FROM_FACTORY = 3;

  /** The threat {@code player}'s side is rid of if it kills {@code enemyUnits} in {@code t}. */
  public static double findThreatRelief(
      final ProData proData,
      final GamePlayer player,
      final Territory t,
      final Collection<Unit> enemyUnits) {
    double relief = 0;
    for (final Unit unit : enemyUnits) {
      final UnitAttachment attachment = unit.getUnitAttachment();
      final GamePlayer owner = unit.getOwner();
      final int attack = attachment.getAttack(owner);
      final int movement = attachment.getMovement(owner);
      if (attack <= 0 || movement <= 0 || Matches.unitIsSea().test(unit)) {
        continue;
      }
      final double defendersPerTarget =
          (double) attack / player.getData().getDiceSides() * proData.getMinCostPerHitPoint();
      relief += defendersPerTarget * findThreatenedWeight(player, t, unit, movement);
      relief +=
          proData.getUnitValue(unit.getType())
              * COST_SHARE_PER_TURN_FROM_FACTORY
              * turnsFromFactory(owner, t, movement);
    }
    return relief;
  }

  private static double findThreatenedWeight(
      final GamePlayer player, final Territory from, final Unit unit, final int movement) {
    final GameMap map = player.getData().getMap();
    if (Matches.unitIsAir().test(unit)) {
      // It needs movement left to land again
      return map.getNeighbors(from, Math.max(1, movement - 1)).stream()
          .mapToDouble(target -> targetWeight(player, target))
          .sum();
    }
    final Predicate<Territory> canEnter =
        ProMatches.territoryCanMoveLandUnits(unit.getOwner(), true);
    final Predicate<Territory> isBlocked = Matches.territoryHasEnemyUnits(unit.getOwner());
    final Set<Territory> open =
        map.getNeighbors(
            from,
            movement,
            (it, next) -> canEnter.test(next) && (it.equals(from) || !isBlocked.test(it)));
    final Set<Territory> shielded = new HashSet<>(map.getNeighbors(from, movement, canEnter));
    shielded.removeAll(open);
    return sumLandWeights(player, open) + SHIELDED_FACTOR * sumLandWeights(player, shielded);
  }

  private static double sumLandWeights(
      final GamePlayer player, final Collection<Territory> targets) {
    return targets.stream()
        .filter(target -> !target.isWater())
        .mapToDouble(target -> targetWeight(player, target))
        .sum();
  }

  private static double targetWeight(final GamePlayer player, final Territory target) {
    if (target.isWater()) {
      return target.anyUnitsMatch(Matches.alliedUnit(player).and(Matches.unitIsSea()))
          ? FLEET_WEIGHT
          : 0;
    }
    if (!Matches.isTerritoryAllied(player).test(target)) {
      return 0;
    }
    return ProMatches.territoryHasInfraFactoryAndIsLand().test(target)
        ? MUST_HOLD_WEIGHT
        : TRADED_LAND_WEIGHT;
  }

  /** How many turns a replacement needs from its owner's nearest factory, up to a cap. */
  private static int turnsFromFactory(
      final GamePlayer owner, final Territory t, final int movement) {
    final GameMap map = owner.getData().getMap();
    final Predicate<Territory> ownFactory =
        Matches.isTerritoryOwnedBy(owner).and(ProMatches.territoryHasInfraFactoryAndIsLand());
    if (ownFactory.test(t)) {
      return 0;
    }
    for (int turns = 1; turns < MAX_TURNS_FROM_FACTORY; turns++) {
      if (map.getNeighbors(t, turns * movement).stream().anyMatch(ownFactory)) {
        return turns;
      }
    }
    return MAX_TURNS_FROM_FACTORY;
  }
}
