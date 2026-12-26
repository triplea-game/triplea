package games.strategy.triplea.delegate.battle.casualty;

import static com.google.common.base.Preconditions.checkArgument;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.properties.GameProperties;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.player.PlayerQuestions;
import games.strategy.triplea.Properties;
import games.strategy.triplea.attachments.UnitAttachment;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.EditDelegate;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.data.CasualtyDetails;
import games.strategy.triplea.delegate.data.CasualtyList;
import games.strategy.triplea.delegate.power.calculator.CombatValue;
import games.strategy.triplea.util.UnitCategory;
import games.strategy.triplea.util.UnitSeparator;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;
import org.triplea.java.collections.CollectionUtils;
import org.triplea.java.collections.IntegerMap;
import org.triplea.util.Tuple;

/**
 * Utility class for determining casualties and selecting casualties. The code was being duplicated
 * all over the place.
 */
@Slf4j
@UtilityClass
public class CasualtySelector {

  public static void clearOolCache() {
    CasualtyOrderOfLosses.clearOolCache();
  }

  /**
   * Selects casualties for the specified battle.
   *
   * @param battleId may be null if we are not in a battle (eg, if this is an aa fire due to
   *     moving).
   */
  public static CasualtyDetails selectCasualties(
      final GamePlayer player,
      final Collection<Unit> targetsToPickFrom,
      final CombatValue combatValue,
      final Territory battleSite,
      final IDelegateBridge bridge,
      final String text,
      final DiceRoll dice,
      final UUID battleId,
      final boolean headLess,
      final int extraHits,
      final boolean allowMultipleHitsPerUnit) {
    if (targetsToPickFrom.isEmpty()) {
      return new CasualtyDetails();
    }
    final GameData data = bridge.getData();

    final Map<Unit, Collection<Unit>> dependents =
        headLess ? Map.of() : CasualtyUtil.getDependents(targetsToPickFrom);

    final int hitsRemaining =
        Properties.getTransportCasualtiesRestricted(data.getProperties())
            ? extraHits
            : dice.getHits();

    // The WeakAi plays the null player (neutrals), but isAi() is false for it.
    if (EditDelegate.getEditMode(data.getProperties()) && !player.isAi() && !player.isNull()) {
      return PlayerQuestions.selectCasualties(
          bridge,
          player,
          targetsToPickFrom,
          dependents,
          hitsRemaining,
          text,
          dice,
          combatValue.getFriendUnits(),
          combatValue.getEnemyUnits(),
          new CasualtyDetails(),
          battleId,
          battleSite,
          allowMultipleHitsPerUnit,
          casualties -> checkCasualties(casualties, targetsToPickFrom, allowMultipleHitsPerUnit));
    }

    if (dice.getHits() == 0) {
      return new CasualtyDetails();
    }

    // Create production cost map, Maybe should do this elsewhere, but in case prices change, we do
    // it here.
    final IntegerMap<UnitType> costs = bridge.getCostsForTuv(player);
    final Tuple<CasualtyList, List<Unit>> defaultCasualtiesAndSortedTargets =
        getDefaultCasualties(
            targetsToPickFrom,
            hitsRemaining,
            player,
            combatValue,
            battleSite,
            costs,
            data,
            allowMultipleHitsPerUnit);
    final CasualtyList defaultCasualties = defaultCasualtiesAndSortedTargets.getFirst();
    final List<Unit> sortedTargetsToPickFrom = defaultCasualtiesAndSortedTargets.getSecond();
    if (sortedTargetsToPickFrom.size() != targetsToPickFrom.size()) {
      throw new IllegalStateException(
          "sortedTargetsToPickFrom must have the same size as targetsToPickFrom list");
    }
    final int totalHitpoints =
        (allowMultipleHitsPerUnit
            ? CasualtyUtil.getTotalHitpointsLeft(sortedTargetsToPickFrom)
            : sortedTargetsToPickFrom.size());

    final boolean autoChooseCasualties =
        hitsRemaining >= totalHitpoints
            || sortedTargetsToPickFrom.size() == 1
            || allTargetsOneTypeOneHitPoint(
                sortedTargetsToPickFrom, dependents, data.getProperties());
    final CasualtyDetails casualtyDetails;
    if (autoChooseCasualties) {
      casualtyDetails = new CasualtyDetails(defaultCasualties, true);
    } else if (defaultCasualties.size() != hitsRemaining) {
      // Should not happen, but has been seen in the wild (#12844). Rather than aborting the
      // battle, surface a diagnostic error to the user (so it can be reported) and fall back
      // to the auto-choose path using whatever defaults we have.
      final String diagnostic =
          String.format(
              "Select Casualties showing different numbers for number of hits to take (%s) vs "
                  + "total size of default casualty selections (%s) in %s (player = %s); "
                  + "targets=%s, dice=%s, allowMultipleHitsPerUnit=%s",
              hitsRemaining,
              defaultCasualties.size(),
              battleSite,
              player.getName(),
              sortedTargetsToPickFrom,
              dice,
              allowMultipleHitsPerUnit);
      log.error(diagnostic);
      bridge.getRemotePlayer(player).reportError(diagnostic);
      casualtyDetails = new CasualtyDetails(defaultCasualties, true);
    } else {
      casualtyDetails =
          PlayerQuestions.selectCasualties(
              bridge,
              player,
              sortedTargetsToPickFrom,
              dependents,
              hitsRemaining,
              text,
              dice,
              combatValue.getFriendUnits(),
              combatValue.getEnemyUnits(),
              defaultCasualties,
              battleId,
              battleSite,
              allowMultipleHitsPerUnit,
              casualties -> {
                checkCasualties(casualties, sortedTargetsToPickFrom, allowMultipleHitsPerUnit);
                final List<Unit> damaged = getDamaged(casualties, allowMultipleHitsPerUnit);
                checkArgument(
                    countHits(casualties.getKilled(), damaged) == hitsRemaining,
                    "Wrong number of casualties selected");
              });
    }

    if (!Properties.getPartialAmphibiousRetreat(data.getProperties())) {
      final boolean unitsWithMarineBonusAndWasAmphibiousKilled =
          casualtyDetails.getKilled().stream()
              .anyMatch(u -> u.getUnitAttachment().getIsMarine() != 0 && u.getWasAmphibious());
      if (unitsWithMarineBonusAndWasAmphibiousKilled) {
        casualtyDetails.ensureUnitsWithPositiveMarineBonusAreKilledLast(sortedTargetsToPickFrom);
      }
    }

    // Prefer units with less movement left to be killed first.
    casualtyDetails.ensureUnitsAreKilledFirst(
        sortedTargetsToPickFrom, Matches.unitIsAir(), Comparator.comparing(Unit::getMovementLeft));

    // Prefer units with most movement left for damage (to have a better chance to get to safety).
    casualtyDetails.ensureUnitsAreDamagedFirst(
        sortedTargetsToPickFrom,
        Matches.unitIsAir(),
        Comparator.comparing(Unit::getMovementLeft).reversed());

    // They die, so the hits that only damaged them don't matter
    casualtyDetails.getDamaged().removeIf(casualtyDetails.getKilled()::contains);
    return casualtyDetails;
  }

  /**
   * Throws an exception with the reason if a player can't choose these casualties, whatever the
   * number of hits.
   */
  private static void checkCasualties(
      final CasualtyDetails casualties,
      final Collection<Unit> targets,
      final boolean allowMultipleHitsPerUnit) {
    final List<Unit> damaged = getDamaged(casualties, allowMultipleHitsPerUnit);
    final Set<Unit> killed = new HashSet<>(casualties.getKilled());
    checkArgument(killed.size() == casualties.getKilled().size(), "A unit can't be lost twice");
    final Set<Unit> offered = new HashSet<>(targets);
    checkArgument(
        offered.containsAll(killed) && offered.containsAll(damaged),
        "Cannot remove enough units of those types");
    for (final Unit unit : new HashSet<>(damaged)) {
      checkArgument(
          killed.contains(unit) || Collections.frequency(damaged, unit) <= getHitsToSurvive(unit),
          "A unit can't survive that many hits");
    }
  }

  /** The damaged units of a player's answer, which only count if a unit can take several hits. */
  private static List<Unit> getDamaged(
      final CasualtyDetails casualties, final boolean allowMultipleHitsPerUnit) {
    return allowMultipleHitsPerUnit ? casualties.getDamaged() : List.of();
  }

  private static int countHits(final Collection<Unit> killedUnits, final List<Unit> damaged) {
    final Set<Unit> killed = new HashSet<>(killedUnits);
    int hits = killed.size();
    for (final Unit unit : new HashSet<>(damaged)) {
      final int hitsOnUnit = Collections.frequency(damaged, unit);
      hits += killed.contains(unit) ? Math.min(hitsOnUnit, getHitsToSurvive(unit)) : hitsOnUnit;
    }
    return hits;
  }

  private static int getHitsToSurvive(final Unit unit) {
    return Math.max(0, unit.getUnitAttachment().getHitPoints() - 1 - unit.getHits());
  }

  /**
   * A unit with two hitpoints will be listed twice if they will die. The first time they are listed
   * it is as damaged. The second time they are listed, it is dead.
   */
  private static Tuple<CasualtyList, List<Unit>> getDefaultCasualties(
      final Collection<Unit> targetsToPickFrom,
      final int hits,
      final GamePlayer player,
      final CombatValue combatValue,
      final Territory battlesite,
      final IntegerMap<UnitType> costs,
      final GameData data,
      final boolean allowMultipleHitsPerUnit) {
    final CasualtyList defaultCasualtySelection = new CasualtyList();
    // Sort units by power and cost in ascending order
    final List<Unit> sorted =
        getCasualtyOrderOfLoss(targetsToPickFrom, player, combatValue, battlesite, costs, data);
    // Remove two hit bb's selecting them first for default casualties
    if (allowMultipleHitsPerUnit) {
      for (final Unit unit : sorted) {
        // Stop if we have already selected as many hits as there are targets
        final int numSelectedCasualties = defaultCasualtySelection.size();
        if (numSelectedCasualties >= hits) {
          return Tuple.of(defaultCasualtySelection, sorted);
        }
        final UnitAttachment ua = unit.getUnitAttachment();
        final int extraHitPoints =
            Math.min((hits - numSelectedCasualties), (ua.getHitPoints() - (1 + unit.getHits())));
        for (int i = 0; i < extraHitPoints; i++) {
          defaultCasualtySelection.addToDamaged(unit);
        }
      }
    }
    // Select units
    for (final Unit unit : sorted) {
      // Stop if we have already selected as many hits as there are targets
      if (defaultCasualtySelection.size() >= hits) {
        return Tuple.of(defaultCasualtySelection, sorted);
      }
      defaultCasualtySelection.addToKilled(unit);
    }
    return Tuple.of(defaultCasualtySelection, sorted);
  }

  public static List<Unit> getCasualtyOrderOfLoss(
      final Collection<Unit> targetsToPickFrom,
      final GamePlayer player,
      final CombatValue combatValue,
      final Territory battlesite,
      final IntegerMap<UnitType> costs,
      final GameData data) {
    return CasualtyOrderOfLosses.sortUnitsForCasualtiesWithSupport(
        CasualtyOrderOfLosses.Parameters.builder()
            .targetsToPickFrom(targetsToPickFrom)
            .player(player)
            .combatValue(combatValue)
            .battlesite(battlesite)
            .costs(costs)
            .data(data)
            .build());
  }

  /**
   * Checks if the given targets are all of one category as defined by <code>
   * UnitSeparator.categorize</code> and if they are not multiple hit units.
   *
   * @param targets a collection of target units
   * @param dependents map of dependent units for target units
   * @param properties game properties
   */
  private static boolean allTargetsOneTypeOneHitPoint(
      final Collection<Unit> targets,
      final Map<Unit, Collection<Unit>> dependents,
      final GameProperties properties) {
    // Units of two types are never one category, so most calls needn't work the categories out
    final UnitType type = CollectionUtils.getAny(targets).getType();
    if (!targets.stream().allMatch(Matches.unitIsOfType(type))) {
      return false;
    }
    final boolean separateByRetreatPossibility = Properties.getPartialAmphibiousRetreat(properties);
    final Set<UnitCategory> categorized =
        UnitSeparator.categorize(
            targets,
            UnitSeparator.SeparatorCategories.builder()
                .retreatPossibility(separateByRetreatPossibility)
                .dependents(dependents)
                .build());
    if (categorized.size() == 1) {
      final UnitCategory unitCategory = CollectionUtils.getAny(categorized);
      return unitCategory.getHitPoints() - unitCategory.getDamaged() <= 1;
    }
    return false;
  }
}
