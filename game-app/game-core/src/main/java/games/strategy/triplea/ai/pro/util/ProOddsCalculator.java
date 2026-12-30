package games.strategy.triplea.ai.pro.util;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.Properties;
import games.strategy.triplea.ai.AiRandom;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.data.ProBattleResult;
import games.strategy.triplea.ai.pro.data.ProTerritory;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.TerritoryEffectHelper;
import games.strategy.triplea.odds.calculator.AggregateResults;
import games.strategy.triplea.odds.calculator.IBattleCalculator;
import games.strategy.triplea.util.TuvUtils;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import org.triplea.java.collections.CollectionUtils;

/** Pro AI odds calculator. */
public class ProOddsCalculator {
  /** How close to the capture floor, in percent, a capture estimate gets re-run. */
  private static final double BORDERLINE_CAPTURE_PERCENTAGE = 10;

  private final IBattleCalculator calc;
  private boolean stopped = false;
  private int retreatAfterRound = -1;
  private @Nullable String attackerOrderOfLosses = null;

  /**
   * What tells two simulated battles apart. Everything else a simulation reads stays the same until
   * {@link ProData} is initialized again, which drops the remembered results. The units are lists
   * because their order can change the result.
   */
  private record Battle(
      Territory territory,
      List<Unit> attackingUnits,
      List<Unit> defendingUnits,
      List<Unit> bombardingUnits,
      List<Integer> hits,
      boolean checkSubmerge,
      boolean retreatWhenOnlyAirLeft,
      int retreatAfterRound,
      @Nullable String attackerOrderOfLosses) {}

  public ProOddsCalculator(final IBattleCalculator calc) {
    this.calc = calc;
  }

  public void stop() {
    stopped = true;
  }

  /**
   * Simulates the specified battle. Prior to the simulation, an estimate is made of the attacker's
   * chance to win the battle. If the estimate indicates the attacker has almost no chance to win,
   * the simulation is not performed, and an appropriate result indicating the defender's success is
   * returned.
   */
  public ProBattleResult estimateAttackBattleResults(
      final ProData proData,
      final Territory t,
      final Collection<Unit> attackingUnits,
      final Collection<Unit> defendingUnits,
      final Collection<Unit> bombardingUnits) {

    final ProBattleResult result =
        checkIfNoAttackersOrDefenders(proData, t, attackingUnits, defendingUnits, true);
    if (result != null) {
      return result;
    }

    // Determine if attackers have no chance
    final double strengthDifference =
        ProBattleUtils.estimateStrengthDifference(t, attackingUnits, defendingUnits);
    if (strengthDifference < 45) {
      return new ProBattleResult(0, -999, false, List.of(), defendingUnits, 1);
    }
    return callBattleCalc(proData, t, attackingUnits, defendingUnits, bombardingUnits);
  }

  /**
   * Like {@link #estimateAttackBattleResults}, but carriers die when the AI's own casualty choice
   * loses them. Other simulations lose them first, so that none seems to survive.
   */
  public ProBattleResult estimateAttackKeepingCarriers(
      final ProData proData,
      final Territory t,
      final Collection<Unit> attackingUnits,
      final Collection<Unit> defendingUnits,
      final Collection<Unit> bombardingUnits) {
    if (attackingUnits.stream().anyMatch(Matches.unitIsCarrier())) {
      attackerOrderOfLosses =
          ProCasualtyUtils.findSeaAttackOrderOfLosses(proData, t, attackingUnits, defendingUnits);
    }
    calc.setAttackerOrderOfLosses(attackerOrderOfLosses);
    try {
      return estimateAttackBattleResults(
          proData, t, attackingUnits, defendingUnits, bombardingUnits);
    } finally {
      calc.setAttackerOrderOfLosses(null);
      attackerOrderOfLosses = null;
    }
  }

  /**
   * Simulates the specified battle. Prior to the simulation, an estimate is made of the defender's
   * chance to win the battle. If the estimate indicates the defender has almost no chance to win,
   * the simulation is not performed, and an appropriate result indicating the attacker's success is
   * returned.
   */
  public ProBattleResult estimateDefendBattleResults(
      final ProData proData,
      final Territory t,
      final Collection<Unit> attackingUnits,
      final Collection<Unit> defendingUnits,
      final Collection<Unit> bombardingUnits) {

    final ProBattleResult result =
        checkIfNoAttackersOrDefenders(proData, t, attackingUnits, defendingUnits, true);
    if (result != null) {
      return result;
    }

    // Determine if defenders have no chance
    final double strengthDifference =
        ProBattleUtils.estimateStrengthDifference(t, attackingUnits, defendingUnits);
    if (strengthDifference > 55) {
      final boolean isLandAndCanOnlyBeAttackedByAir =
          !t.isWater()
              && !attackingUnits.isEmpty()
              && attackingUnits.stream().allMatch(Matches.unitIsAir());
      return new ProBattleResult(
          100 + strengthDifference,
          999 + strengthDifference,
          !isLandAndCanOnlyBeAttackedByAir,
          attackingUnits,
          List.of(),
          1);
    }
    return callBattleCalc(proData, t, attackingUnits, defendingUnits, bombardingUnits);
  }

  public ProBattleResult estimateDefendBattleResults(
      final ProData proData, final ProTerritory proTerritory, final Collection<Unit> defenders) {
    return estimateDefendBattleResults(
        proData,
        proTerritory.getTerritory(),
        proTerritory.getMaxEnemyUnits(),
        defenders,
        proTerritory.getMaxEnemyBombardUnits());
  }

  public ProBattleResult calculateBattleResultsNoSubmerge(
      final ProData proData,
      final Territory t,
      final Collection<Unit> attackingUnits,
      final Collection<Unit> defendingUnits,
      final Collection<Unit> bombardingUnits) {
    return calculateBattleResults(
        proData, t, attackingUnits, defendingUnits, bombardingUnits, false);
  }

  public ProBattleResult calculateBattleResults(
      final ProData proData, final ProTerritory proTerritory, final Collection<Unit> defenders) {
    return calculateBattleResults(
        proData,
        proTerritory.getTerritory(),
        proTerritory.getMaxEnemyUnits(),
        defenders,
        proTerritory.getMaxEnemyBombardUnits());
  }

  public ProBattleResult calculateBattleResults(
      final ProData proData, final ProTerritory proTerritory) {
    return calculateBattleResults(proData, proTerritory, proTerritory.getAllDefenders());
  }

  public ProBattleResult calculateBattleResults(
      final ProData proData,
      final Territory t,
      final Collection<Unit> attackingUnits,
      final Collection<Unit> defendingUnits,
      final Collection<Unit> bombardingUnits) {
    return calculateBattleResults(
        proData, t, attackingUnits, defendingUnits, bombardingUnits, true);
  }

  private ProBattleResult calculateBattleResults(
      final ProData proData,
      final Territory t,
      final Collection<Unit> attackingUnits,
      final Collection<Unit> defendingUnits,
      final Collection<Unit> bombardingUnits,
      final boolean checkSubmerge) {
    final ProBattleResult result =
        checkIfNoAttackersOrDefenders(proData, t, attackingUnits, defendingUnits, checkSubmerge);
    if (result != null) {
      return result;
    }
    return callBattleCalc(
        proData, t, attackingUnits, defendingUnits, bombardingUnits, checkSubmerge);
  }

  private static ProBattleResult checkIfNoAttackersOrDefenders(
      final ProData proData,
      final Territory t,
      final Collection<Unit> attackingUnits,
      final Collection<Unit> defendingUnits,
      final boolean checkSubmerge) {
    final boolean hasNoDefenders =
        defendingUnits.stream().noneMatch(Matches.unitIsNotInfrastructure());
    final boolean isLandAndCanOnlyBeAttackedByAir =
        !t.isWater()
            && !attackingUnits.isEmpty()
            && attackingUnits.stream().allMatch(Matches.unitIsAir());
    if (attackingUnits.isEmpty() || (hasNoDefenders && isLandAndCanOnlyBeAttackedByAir)) {
      return new ProBattleResult();
    } else if (hasNoDefenders) {
      final List<Unit> mainCombatDefenders =
          CollectionUtils.getMatches(
              defendingUnits, Matches.unitCanBeInBattle(false, !t.isWater(), 1, true));
      final double tuv = TuvUtils.getTuv(mainCombatDefenders, proData.getUnitValueMap());
      return new ProBattleResult(100, 0.1 + tuv, true, attackingUnits, List.of(), 0);
    } else if (checkSubmerge
        && canSubmergeBeforeBattle(proData.getData(), attackingUnits, defendingUnits)) {
      return new ProBattleResult();
    }
    return null;
  }

  /** Whether all {@code defendingUnits} can evade {@code attackingUnits} before any shots. */
  public static boolean canSubmergeBeforeBattle(
      final GameState data,
      final Collection<Unit> attackingUnits,
      final Collection<Unit> defendingUnits) {
    return Properties.getSubRetreatBeforeBattle(data.getProperties())
        && defendingUnits.stream().allMatch(Matches.unitCanEvade())
        && attackingUnits.stream().noneMatch(Matches.unitIsDestroyer());
  }

  /**
   * Simulates the specified battle with the attacker retreating once {@code rounds} rounds have
   * been fought (a strafe). The TUV swing then counts only the losses before the retreat.
   */
  public ProBattleResult callBattleCalcRetreatAfterRound(
      final ProData proData,
      final Territory t,
      final Collection<Unit> attackingUnits,
      final Collection<Unit> defendingUnits,
      final Collection<Unit> bombardingUnits,
      final int rounds) {
    calc.setRetreatAfterRound(rounds);
    retreatAfterRound = rounds;
    try {
      return callBattleCalc(proData, t, attackingUnits, defendingUnits, bombardingUnits, true);
    } finally {
      calc.setRetreatAfterRound(-1);
      retreatAfterRound = -1;
    }
  }

  public ProBattleResult callBattleCalcWithRetreatAir(
      final ProData proData,
      final Territory t,
      final Collection<Unit> attackingUnits,
      final Collection<Unit> defendingUnits,
      final Collection<Unit> bombardingUnits) {
    return callBattleCalc(proData, t, attackingUnits, defendingUnits, bombardingUnits, true, true);
  }

  public ProBattleResult callBattleCalc(
      final ProData proData,
      final Territory t,
      final Collection<Unit> attackingUnits,
      final Collection<Unit> defendingUnits,
      final Collection<Unit> bombardingUnits) {
    return callBattleCalc(proData, t, attackingUnits, defendingUnits, bombardingUnits, true);
  }

  private ProBattleResult callBattleCalc(
      final ProData proData,
      final Territory t,
      final Collection<Unit> attackingUnits,
      final Collection<Unit> defendingUnits,
      final Collection<Unit> bombardingUnits,
      final boolean checkSubmerge) {
    return callBattleCalc(
        proData, t, attackingUnits, defendingUnits, bombardingUnits, checkSubmerge, false);
  }

  /** Simulates the specified battle, or returns the result of an earlier identical simulation. */
  private ProBattleResult callBattleCalc(
      final ProData proData,
      final Territory t,
      final Collection<Unit> attackingUnits,
      final Collection<Unit> defendingUnits,
      final Collection<Unit> bombardingUnits,
      final boolean checkSubmerge,
      final boolean retreatWhenOnlyAirLeft) {
    if (stopped || attackingUnits.isEmpty() || defendingUnits.isEmpty()) {
      return new ProBattleResult();
    }
    final Battle battle =
        new Battle(
            t,
            List.copyOf(attackingUnits),
            List.copyOf(defendingUnits),
            List.copyOf(bombardingUnits),
            Stream.of(attackingUnits, defendingUnits, bombardingUnits)
                .flatMap(Collection::stream)
                .map(Unit::getHits)
                .toList(),
            checkSubmerge,
            retreatWhenOnlyAirLeft,
            retreatAfterRound,
            attackerOrderOfLosses);
    final ProBattleResult known = proData.getBattleResults().get(battle);
    if (known != null) {
      return known;
    }
    final ProBattleResult result =
        simulateBattle(
            proData,
            t,
            t.isWater() ? withoutAlliedCargo(attackingUnits) : attackingUnits,
            defendingUnits,
            bombardingUnits,
            checkSubmerge,
            retreatWhenOnlyAirLeft,
            false);
    // NaN if the calculator has no data yet
    if (!Double.isNaN(result.getWinPercentage())) {
      proData.getBattleResults().put(battle, result);
    }
    return result;
  }

  /**
   * Fights a battle a single time: the units remaining are those of that one battle. Planes leave
   * once no land unit is left to take the territory.
   */
  ProBattleResult fightOnce(
      final ProData proData,
      final Territory t,
      final Collection<Unit> attackingUnits,
      final Collection<Unit> defendingUnits,
      final Collection<Unit> bombardingUnits) {
    return simulateBattle(
        proData, t, attackingUnits, defendingUnits, bombardingUnits, false, true, true);
  }

  private ProBattleResult simulateBattle(
      final ProData proData,
      final Territory t,
      final Collection<Unit> attackingUnits,
      final Collection<Unit> defendingUnits,
      final Collection<Unit> bombardingUnits,
      final boolean checkSubmerge,
      final boolean retreatWhenOnlyAirLeft,
      final boolean once) {
    final GameData data = t.getData();

    final GamePlayer attacker = CollectionUtils.getAny(attackingUnits).getOwner();
    final GamePlayer defender = CollectionUtils.getAny(defendingUnits).getOwner();

    // Escorts and interceptors killed in a preceding air battle never reach the main battle, but
    // still count toward the TUV swing below, which starts from the original units
    final ProAirBattleEstimator.Outcome airBattle =
        ProAirBattleEstimator.estimate(
            data,
            attackingUnits,
            defendingUnits,
            u -> proData.getUnitValueMap().getInt(u.getType()),
            AiRandom.get());
    final Collection<Unit> mainBattleAttackers =
        airBattle.isEmpty() ? attackingUnits : minus(attackingUnits, airBattle.attackersLost());
    final Collection<Unit> mainBattleDefenders =
        airBattle.isEmpty() ? defendingUnits : minus(defendingUnits, airBattle.defendersLost());
    if (mainBattleAttackers.isEmpty()) {
      return airBattleWipedOutAttackers(proData, t, attackingUnits, defendingUnits, airBattle);
    }
    if (!airBattle.isEmpty()
        && mainBattleDefenders.stream().noneMatch(Matches.unitIsNotInfrastructure())) {
      return airBattleClearedDefenders(proData, t, mainBattleAttackers, defendingUnits, airBattle);
    }

    final int minArmySize = Math.min(mainBattleAttackers.size(), mainBattleDefenders.size());
    final int runCount = once ? 1 : Math.max(16, 100 - minArmySize);
    AggregateResults results =
        calc.calculate(
            attacker,
            defender,
            t,
            mainBattleAttackers,
            mainBattleDefenders,
            bombardingUnits,
            TerritoryEffectHelper.getEffects(t),
            retreatWhenOnlyAirLeft,
            runCount);

    // Hard Beta's capture floor sits inside the sampling noise of a small run, so a borderline
    // capture gets more runs before the AI commits to or drops the attack
    if (proData.isBeta()
        && !once
        && !t.isWater()
        && Math.abs(capturePercentage(results) - proData.getMinWinPercentage())
            < BORDERLINE_CAPTURE_PERCENTAGE) {
      // Results can't be merged across calculators, so rerun at the full 4x sample size
      results =
          calc.calculate(
              attacker,
              defender,
              t,
              mainBattleAttackers,
              mainBattleDefenders,
              bombardingUnits,
              TerritoryEffectHelper.getEffects(t),
              retreatWhenOnlyAirLeft,
              4 * runCount);
    }

    // Find battle result statistics
    final double winPercentage = results.getAttackerWinPercent() * 100;
    final Collection<Unit> averageAttackersRemaining = results.getAverageAttackingUnitsRemaining();
    final Collection<Unit> averageDefendersRemaining = results.getAverageDefendingUnitsRemaining();
    final List<Unit> mainCombatAttackers = mainCombat(attackingUnits, true, t);
    final List<Unit> mainCombatDefenders = mainCombat(defendingUnits, false, t);
    double tuvSwing =
        results.getAverageTuvSwing(
            attacker, mainCombatAttackers, defender, mainCombatDefenders, data);

    // Set TUV swing for neutrals
    if (Matches.territoryIsNeutralButNotWater().test(t)) {
      final double attackingUnitValue =
          TuvUtils.getTuv(mainCombatAttackers, proData.getUnitValueMap());
      final double remainingUnitValue =
          results
              .getAverageTuvOfUnitsLeftOver(proData.getUnitValueMap(), proData.getUnitValueMap())
              .getFirst();
      tuvSwing = remainingUnitValue - attackingUnitValue;
    }

    // Remove TUV and add to remaining units for defenders that can submerge before battle
    if (tuvSwing > 0
        && checkSubmerge
        && canSubmergeBeforeBattle(data, attackingUnits, defendingUnits)) {
      final List<Unit> defendingSubsKilled =
          CollectionUtils.getMatches(defendingUnits, Matches.unitCanEvade());
      defendingSubsKilled.removeAll(averageDefendersRemaining);
      averageDefendersRemaining.addAll(defendingSubsKilled);
      final int subTuv = TuvUtils.getTuv(defendingSubsKilled, proData.getUnitValueMap());
      tuvSwing = Math.max(0, tuvSwing - subTuv);
    }

    // Create battle result object
    final boolean hasLandUnitsRemaining;
    if (t.isWater()) {
      hasLandUnitsRemaining = !averageAttackersRemaining.isEmpty();
    } else {
      hasLandUnitsRemaining = averageAttackersRemaining.stream().anyMatch(Matches.unitIsLand());
    }
    return new ProBattleResult(
        winPercentage,
        tuvSwing,
        hasLandUnitsRemaining,
        averageAttackersRemaining,
        averageDefendersRemaining,
        results.getAverageBattleRoundsFought(),
        proData.isBeta() && !t.isWater()
            ? capturePercentage(results)
            : hasLandUnitsRemaining ? winPercentage : 0);
  }

  private static List<Unit> minus(final Collection<Unit> units, final Collection<Unit> removed) {
    final List<Unit> result = new ArrayList<>(units);
    result.removeAll(removed);
    return result;
  }

  /** Every attacker died in the air battle, so the main battle is never fought. */
  private static ProBattleResult airBattleWipedOutAttackers(
      final ProData proData,
      final Territory t,
      final Collection<Unit> attackingUnits,
      final Collection<Unit> defendingUnits,
      final ProAirBattleEstimator.Outcome airBattle) {
    final double tuvSwing =
        TuvUtils.getTuv(airBattle.defendersLost(), proData.getUnitValueMap())
            - TuvUtils.getTuv(mainCombat(attackingUnits, true, t), proData.getUnitValueMap());
    return new ProBattleResult(
        0, tuvSwing, false, List.of(), minus(defendingUnits, airBattle.defendersLost()), 1);
  }

  /** Every defender was an interceptor that died in the air battle. */
  private static ProBattleResult airBattleClearedDefenders(
      final ProData proData,
      final Territory t,
      final Collection<Unit> survivingAttackers,
      final Collection<Unit> defendingUnits,
      final ProAirBattleEstimator.Outcome airBattle) {
    if (!t.isWater() && survivingAttackers.stream().allMatch(Matches.unitIsAir())) {
      return new ProBattleResult();
    }
    final double tuvSwing =
        0.1
            + TuvUtils.getTuv(mainCombat(defendingUnits, false, t), proData.getUnitValueMap())
            - TuvUtils.getTuv(airBattle.attackersLost(), proData.getUnitValueMap());
    return new ProBattleResult(100, tuvSwing, true, survivingAttackers, List.of(), 1);
  }

  /** The standard calculator leaves an ally's cargo out of the survivors, so it would seem lost. */
  private static Collection<Unit> withoutAlliedCargo(final Collection<Unit> attackingUnits) {
    final Predicate<Unit> aboardAnAlly =
        unit ->
            unit.getTransportedBy() != null
                && !unit.getTransportedBy().isOwnedBy(unit.getOwner())
                // otherwise the unit may be the attacker's own, aboard an ally's transport
                && attackingUnits.contains(unit.getTransportedBy());
    return CollectionUtils.getMatches(
        attackingUnits, Matches.unitIsLand().and(aboardAnAlly).negate());
  }

  /**
   * The units that can be lost in the battle: those that fight, and at sea the cargo, aboard or
   * planned.
   */
  private static List<Unit> mainCombat(
      final Collection<Unit> units, final boolean attacking, final Territory t) {
    final Predicate<Unit> fights = Matches.unitCanBeInBattle(attacking, !t.isWater(), 1, true);
    return CollectionUtils.getMatches(
        units, t.isWater() ? fights.or(Matches.unitIsLand()) : fights);
  }

  /** Percent of simulated battles the attacker won with a land unit left. */
  private static double capturePercentage(final AggregateResults results) {
    return 100.0 * results.getAttackerCaptureCount() / results.getRollCount();
  }
}
