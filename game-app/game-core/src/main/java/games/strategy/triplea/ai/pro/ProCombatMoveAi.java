package games.strategy.triplea.ai.pro;

import static games.strategy.triplea.ai.pro.util.ProUtils.summarizeUnits;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.Properties;
import games.strategy.triplea.UnitUtils;
import games.strategy.triplea.ai.pro.data.ProBattleResult;
import games.strategy.triplea.ai.pro.data.ProMyMoveOptions;
import games.strategy.triplea.ai.pro.data.ProOtherMoveOptions;
import games.strategy.triplea.ai.pro.data.ProPurchaseOption;
import games.strategy.triplea.ai.pro.data.ProTerritory;
import games.strategy.triplea.ai.pro.data.ProTerritoryManager;
import games.strategy.triplea.ai.pro.data.ProTransport;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProAirliftPlanner;
import games.strategy.triplea.ai.pro.util.ProBattleUtils;
import games.strategy.triplea.ai.pro.util.ProCaptureChainUtils;
import games.strategy.triplea.ai.pro.util.ProMatches;
import games.strategy.triplea.ai.pro.util.ProMoveUtils;
import games.strategy.triplea.ai.pro.util.ProNationalObjectiveUtils;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.ai.pro.util.ProPurchaseUtils;
import games.strategy.triplea.ai.pro.util.ProSeaBlockerUtils;
import games.strategy.triplea.ai.pro.util.ProSortMoveOptionsUtils;
import games.strategy.triplea.ai.pro.util.ProTerritoryValueUtils;
import games.strategy.triplea.ai.pro.util.ProThreatUtils;
import games.strategy.triplea.ai.pro.util.ProTransportUtils;
import games.strategy.triplea.ai.pro.util.ProUtils;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.battle.AirBattle;
import games.strategy.triplea.delegate.battle.ScrambleLogic;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import org.triplea.java.collections.CollectionUtils;

/** Pro combat move AI. */
public class ProCombatMoveAi {

  /** TUV a strafe must gain over taking the territory. */
  private static final double STRAFE_MARGIN = 2;

  /** Chance in percent that I or an ally takes a capital, from which I attack it at bad odds. */
  private static final double MIN_ALLIED_CAPTURE_PERCENTAGE = 60;

  /** Most rounds a strafe fights before retreating. */
  private static final int STRAFE_MAX_ROUNDS = 2;

  /** Weight of the enemy's counter-attack TUV swing in a trade's value, as in the attack value. */
  private static final double TRADE_COUNTER_WEIGHT = 2.0 / 3;

  /**
   * Least gain, in TUV, that sends a spare plane to an attack. A gain is the difference of two
   * simulations of about 100 battles, so a smaller one is mostly sampling noise.
   */
  private static final double MIN_PLANE_GAIN = 1;

  /** Least chance to capture, in percent, of an attack that planes join but can't retreat from. */
  private static final double MIN_SAFE_CAPTURE = 95;

  /** Chance to capture, in percent, from which more planes would hardly add to it. */
  private static final double SETTLED_CAPTURE = 98;

  /** Least chance to win, in percent, a sea battle that is only worth it with ships left out. */
  private static final double MIN_WIN_WITHOUT_SHIPS = 80;

  /** What a bomber's raid is expected to cost the enemy. */
  private static final int RAID_DAMAGE = 3;

  private static final int MIN_BOMBING_SCORE = 4; // Avoid bombing low production factories with AA

  /** How many other sets of battles Hard Beta tries when it chooses which battles to fight. */
  static final int BATTLE_SET_TRIALS = 5;

  private final AbstractProAi ai;
  private final ProData proData;
  private final ProOddsCalculator calc;
  private final int battleSetTrials;
  private GameData data;
  private GamePlayer player;
  private ProTerritoryManager territoryManager;
  private boolean isDefensive;
  private boolean isBombing;

  /** Where planes can land after their attack, and what they risk there. Hard Beta only. */
  private @Nullable ProPlaneLandings planeLandings;

  /**
   * Whether planes choose among all attacks by value. Else attacks on land I can't hold get theirs
   * first, and a better one on land I can hold may go without. Hard Beta tries both.
   */
  private boolean planesMayFillHeldLandFirst;

  /** Creates a planner that plans by the rules alone, as fast as they allow. */
  ProCombatMoveAi(final AbstractProAi ai) {
    this(ai, 0);
  }

  /**
   * Creates a planner that tries up to {@code battleSetTrials} other sets of battles when it
   * chooses which to fight; 0 keeps the rules' choice.
   */
  ProCombatMoveAi(final AbstractProAi ai, final int battleSetTrials) {
    this.ai = ai;
    this.proData = ai.getProData();
    this.battleSetTrials = battleSetTrials;
    calc = ai.getCalc();
  }

  Map<Territory, ProTerritory> doCombatMove(final IMoveDelegate moveDel) {
    ProLogger.info("Starting combat move phase");

    // Current data at the start of combat move
    data = proData.getData();
    player = proData.getPlayer();
    territoryManager = new ProTerritoryManager(calc, proData);

    // Determine whether capital is threatened, and I should be in a defensive stance
    isDefensive =
        !ProBattleUtils.territoryHasLocalLandSuperiority(
            proData, proData.getMyCapital(), ProBattleUtils.MEDIUM_RANGE, player);
    isBombing = false;
    planeLandings = null;
    planesMayFillHeldLandFirst = false;
    ProLogger.debug("Currently in defensive stance: " + isDefensive);

    // Find the maximum number of units that can attack each territory and max enemy defenders
    territoryManager.populateAttackOptions();
    territoryManager.populateEnemyDefenseOptions();

    // Remove territories that aren't worth attacking and prioritize the remaining ones
    final List<ProTerritory> attackOptions =
        territoryManager.removeTerritoriesThatCantBeConquered();
    final List<Territory> clearedTerritories = getTerritories(attackOptions);
    territoryManager.populateEnemyAttackOptions(clearedTerritories, clearedTerritories);
    determineTerritoriesThatCanBeHeld(attackOptions, clearedTerritories);
    prioritizeAttackOptions(player, attackOptions);
    removeTerritoriesThatArentWorthAttacking(attackOptions);

    // Determine which territories to attack and the units to attack each with
    final List<ProTerritory> removedBySelection = new ArrayList<>();
    if (battleSetTrials > 0) {
      planBestBattleSet(attackOptions, removedBySelection);
    } else {
      determineTerritoriesToAttack(attackOptions, removedBySelection);
      planAttacks(attackOptions, removedBySelection);
    }

    if (proData.isBeta()) {
      openAlliedAttackOnCapital(attackOptions);
    }

    // Fight some attacks I can't hold for a round or two, then retreat
    final Map<String, Integer> strafeRetreats = proData.isBeta() ? planStrafes() : Map.of();

    // Determine if capital can be held if I still own it, or if I'm about to retake it
    if (proData.getMyCapital() != null && proData.getMyCapital().isOwnedBy(player)) {
      removeAttacksUntilCapitalCanBeHeld(
          attackOptions, proData.getPurchaseOptions().getLandOptions());
      if (proData.isBeta()) {
        attackOptions.stream()
            .filter(attack -> !attack.isStrafing())
            .filter(attack -> !strafeRetreats.containsKey(attack.getTerritory().getName()))
            .forEach(this::spareExposedAttackers);
      }
    } else if (proData.getMyCapital() != null && proData.isBeta()) {
      removeAttacksUntilRecapturedCapitalCanBeHeld(attackOptions);
    }

    // Check if any subs in contested territory that's not being attacked
    checkContestedSeaTerritories();

    if (proData.canLandBehindSeaBattle()) {
      dropLandingsBehindUnfoughtZones();
    }
    dropLandingsBlockedByEnemySubs();
    if (proData.isBeta()) {
      releaseSeaBlockersFromAttacks();
      sendIdlePlanesFromCarriers();
    }

    planParadrops();

    // Calculate attack routes and perform moves
    doMove(territoryManager.getAttackOptions().getTerritoryMap(), moveDel, data, player);

    // Set strafing territories to avoid retreats
    ai.setStoredStrafingTerritories(territoryManager.getStrafingTerritories());
    ai.setStoredStrafeRetreats(strafeRetreats);
    ProLogger.info("Strafing territories: " + territoryManager.getStrafingTerritories());

    // Log results
    ProLogger.info("Logging results");
    logAttackMoves(attackOptions);

    final Map<Territory, ProTerritory> result =
        territoryManager.getAttackOptions().getTerritoryMap();
    territoryManager = null;
    return result;
  }

  /** Sends idle air transports to drop paratroopers on undefended enemy land I can hold. */
  private void planParadrops() {
    final Map<Territory, ProTerritory> attackMap =
        territoryManager.getAttackOptions().getTerritoryMap();
    ProAirliftPlanner.planDrops(
        data,
        player,
        proData,
        proData.getMyUnitTerritories(),
        attackMap,
        proData::getUnitTerritory,
        (target, paratroopers) -> canHoldParadrop(attackMap, target, paratroopers));
  }

  private boolean canHoldParadrop(
      final Map<Territory, ProTerritory> attackMap,
      final Territory target,
      final List<Unit> paratroopers) {
    final List<Territory> cleared = new ArrayList<>(attackMap.keySet());
    cleared.add(target);
    territoryManager.populateEnemyAttackOptions(cleared, List.of(target));
    final ProTerritory enemyAttack = territoryManager.getEnemyAttackOptions().getMax(target);
    if (enemyAttack == null) {
      return true;
    }
    final Set<Unit> enemyUnits = new HashSet<>(enemyAttack.getMaxUnits());
    enemyUnits.addAll(enemyAttack.getMaxAmphibUnits());
    final ProBattleResult counterAttack =
        calc.calculateBattleResults(
            proData, target, enemyUnits, paratroopers, enemyAttack.getMaxBombardUnits());
    return canHoldAgainstCounterAttack(target, counterAttack);
  }

  void doMove(
      final Map<Territory, ProTerritory> attackMap,
      final IMoveDelegate moveDel,
      final GameData data,
      final GamePlayer player) {
    this.data = data;
    this.player = player;

    // Airlifts go first: an air transport that has already moved can't carry paratroopers.
    final List<MoveDescription> airlifts =
        ProAirliftPlanner.planAirlifts(data, player, attackMap, proData::getUnitTerritory);
    final Set<Unit> airlifted =
        airlifts.stream().flatMap(move -> move.getUnits().stream()).collect(Collectors.toSet());
    ProMoveUtils.doMove(proData, airlifts, moveDel);
    final List<MoveDescription> attackMoves =
        ProMoveUtils.calculateMoveRoutes(proData, player, attackMap, true);
    attackMoves.removeIf(move -> move.getUnits().stream().anyMatch(airlifted::contains));
    ProMoveUtils.doMove(proData, attackMoves, moveDel);
    ProMoveUtils.doMove(
        proData, ProMoveUtils.calculateAmphibRoutes(proData, player, attackMap, true), moveDel);
    ProMoveUtils.doMove(
        proData, ProMoveUtils.calculateBombardMoveRoutes(proData, player, attackMap), moveDel);
    isBombing = true;
    ProMoveUtils.doMove(
        proData, ProMoveUtils.calculateBombingRoutes(proData, player, attackMap), moveDel);
    isBombing = false;
  }

  boolean isBombing() {
    return isBombing;
  }

  private void prioritizeAttackOptions(
      final GamePlayer player, final List<ProTerritory> attackOptions) {

    ProLogger.info("Prioritizing territories to try to attack");

    // Calculate value of attacking territory
    for (final Iterator<ProTerritory> it = attackOptions.iterator(); it.hasNext(); ) {
      final ProTerritory patd = it.next();
      final Territory t = patd.getTerritory();

      // Determine territory attack properties
      final List<Unit> defendingUnits =
          CollectionUtils.getMatches(
              patd.getMaxEnemyDefenders(player), ProMatches.unitIsEnemyAndNotInfa(player));
      final boolean isAdjacentToMyCapital =
          !data.getMap().getNeighbors(t, Matches.territoryIs(proData.getMyCapital())).isEmpty();

      final int production = productionWithObjectives(t);

      // Calculate attack value for prioritization
      double attackValue =
          ProScoring.attackPriority(
              new ProScoring.AttackTarget(
                  patd.getMaxBattleResult().getTuvSwing()
                      + findExpectedThreatRelief(t, patd.getMaxBattleResult()),
                  production,
                  !t.isWater(),
                  ProUtils.isNeutralLand(t),
                  patd.isCanHold(),
                  patd.isNeedAmphibUnits(),
                  !t.isWater() && defendingUnits.isEmpty() && !patd.isNeedAmphibUnits(),
                  isAdjacentToMyCapital
                      && ProMatches.territoryIsEnemyNotPassiveNeutralLand(player).test(t),
                  ProMatches.territoryHasInfraFactoryAndIsLand().test(t),
                  ProUtils.isFfa(data, player),
                  isCapitalWorthTargeting(patd, player, data)));

      // Check if a negative value neutral territory should be attacked
      if (attackValue <= 0 && !patd.isNeedAmphibUnits() && ProUtils.isNeutralLand(t)) {

        // Determine enemy neighbor territory production value for neutral land territories
        double nearbyEnemyValue = 0;
        final List<Territory> cantReachEnemyTerritories = new ArrayList<>();
        final Set<Territory> nearbyTerritories =
            data.getMap().getNeighbors(t, ProMatches.territoryCanMoveLandUnits(player, true));
        final List<Territory> nearbyEnemyTerritories =
            CollectionUtils.getMatches(nearbyTerritories, Matches.isTerritoryEnemy(player));
        final List<Territory> nearbyTerritoriesWithOwnedUnits =
            CollectionUtils.getMatches(nearbyTerritories, Matches.territoryHasUnitsOwnedBy(player));
        for (final Territory nearbyEnemyTerritory : nearbyEnemyTerritories) {
          boolean allAlliedNeighborsHaveRoute = true;
          for (final Territory nearbyAlliedTerritory : nearbyTerritoriesWithOwnedUnits) {
            final int distance =
                data.getMap()
                    .getDistanceIgnoreEndForCondition(
                        nearbyAlliedTerritory,
                        nearbyEnemyTerritory,
                        ProMatches.territoryIsEnemyNotPassiveNeutralOrAllied(player));
            if (distance < 0 || distance > 2) {
              allAlliedNeighborsHaveRoute = false;
              break;
            }
          }
          if (!allAlliedNeighborsHaveRoute) {
            final double value =
                ProTerritoryValueUtils.findTerritoryAttackValue(
                    proData, player, nearbyEnemyTerritory);
            if (value > 0) {
              nearbyEnemyValue += value;
            }
            cantReachEnemyTerritories.add(nearbyEnemyTerritory);
          }
        }
        ProLogger.debug(
            t.getName()
                + " calculated nearby enemy value="
                + nearbyEnemyValue
                + " from "
                + cantReachEnemyTerritories);
        if (nearbyEnemyValue > 0) {
          ProLogger.trace(t.getName() + " updating negative neutral attack value=" + attackValue);
          attackValue = nearbyEnemyValue * .001 / (1 - attackValue);
        } else {

          // Check if overwhelming attack strength (more than 5 times)
          final double strengthDifference =
              ProBattleUtils.estimateStrengthDifference(
                  t, patd.getMaxUnits(), patd.getMaxEnemyDefenders(player));
          ProLogger.debug(t.getName() + " calculated strengthDifference=" + strengthDifference);
          if (strengthDifference > 500) {
            ProLogger.trace(t.getName() + " updating negative neutral attack value=" + attackValue);
            attackValue = strengthDifference * .00001 / (1 - attackValue);
          }
        }
      }

      // Remove negative value territories
      patd.setValue(attackValue);
      if (attackValue <= 0
          || (isDefensive
              && attackValue <= 8
              && data.getMap().getDistance(proData.getMyCapital(), t) <= 3)) {
        ProLogger.debug(
            "Removing territory that has a negative attack value: "
                + t.getName()
                + ", AttackValue="
                + patd.getValue());
        it.remove();
      }
    }

    // Sort attack territories by value
    attackOptions.sort(Comparator.comparingDouble(ProTerritory::getValue).reversed());

    // Log prioritized territories
    for (final ProTerritory patd : attackOptions) {
      ProLogger.debug(
          "AttackValue="
              + patd.getValue()
              + ", TUVSwing="
              + patd.getMaxBattleResult().getTuvSwing()
              + ", isAmphib="
              + patd.isNeedAmphibUnits()
              + ", "
              + patd.getTerritory().getName());
    }
  }

  /**
   * Plans the attacks on the territories chosen in {@code attackOptions}: which of them are worth
   * it, and with which units. Leaves the attacks that remain in {@code attackOptions}; a landing
   * whose transports would be lost stays in it without units.
   *
   * @param removedBySelection the candidates that weren't chosen; a landing among them can return
   */
  private void planAttacks(
      final List<ProTerritory> attackOptions, final List<ProTerritory> removedBySelection) {
    // Determine which territories can be held and remove any that aren't worth attacking
    refreshEnemyAttackOptions(attackOptions);
    removeTerritoriesThatArentWorthAttacking(attackOptions);

    if (proData.isBeta()) {
      planeLandings = new ProPlaneLandings(calc, proData, getTerritories(attackOptions));
    }

    // Determine how many units to attack each territory with
    final Map<Unit, Set<Territory>> moveOptionsBeforeGuards =
        new HashMap<>(territoryManager.getAttackOptions().getUnitMoveMap());
    List<Unit> alreadyMovedUnits = moveOneDefenderToLandTerritoriesBorderingEnemy(attackOptions);
    final List<ProTerritory> beforeWorthCheck = new ArrayList<>(attackOptions);
    determineUnitsToAttackWith(attackOptions, alreadyMovedUnits);
    final List<Unit> guards = List.copyOf(alreadyMovedUnits);
    if (proData.isBeta() && attackOptions.size() < beforeWorthCheck.size()) {
      alreadyMovedUnits =
          releaseGuardsThatCostAnAttack(
              attackOptions, beforeWorthCheck, alreadyMovedUnits, moveOptionsBeforeGuards);
    }
    if (proData.isBeta()) {
      final List<ProTerritory> beforeLeavingOut = List.copyOf(attackOptions);
      giveUpCheapAttacksForBetterOnes(attackOptions, beforeWorthCheck, alreadyMovedUnits, guards);
      final boolean leftSomeOut = !attackOptions.containsAll(beforeLeavingOut);
      final List<ProTerritory> dropped =
          dropAttacksThatCostTooMuch(attackOptions, alreadyMovedUnits);
      if (leftSomeOut && !dropped.isEmpty()) {
        planAgainWithoutDroppedOnes(
            attackOptions, beforeLeavingOut, dropped, alreadyMovedUnits, guards);
      }
    }
    reAddRemovedAmphibAttacks(
        attackOptions, beforeWorthCheck, removedBySelection, alreadyMovedUnits);

    // Get all transport final territories
    ProMoveUtils.calculateAmphibRoutes(
        proData, player, territoryManager.getAttackOptions().getTerritoryMap(), true);

    // Determine max enemy counter-attack units and remove territories where transports are exposed
    if (proData.isBeta()) {
      // The options found so far miss the unload zones of landings that were planned later
      refreshEnemyAttackOptions(attackOptions);
    }
    final Set<Territory> exposedLandings = removeTerritoriesWhereTransportsAreExposed();
    if (proData.isBeta() && !exposedLandings.isEmpty()) {
      attackWithoutLandingIn(
          exposedLandings, attackOptions, beforeWorthCheck, removedBySelection, alreadyMovedUnits);
    }
  }

  /**
   * Chooses the battles as a set. {@link #keepAttacksThatFit} never gives up a battle it has kept,
   * so one battle can crowd out several that are worth more together. This looks for battles to
   * give up, plans the attacks with and without them in full, and keeps the plan whose attacks are
   * worth more: a battle that the worth checks drop again adds nothing, nor does a landing whose
   * transports would be lost. The steps after the plan can still drop attacks from either.
   *
   * <p>Every choice starts from the same planning state. So unless giving battles up wins, the
   * attacks are planned as by the rules alone.
   *
   * @param attackOptions every battle to choose from, by priority; replaced by the attacks planned
   * @param removedBySelection filled with the candidates that weren't chosen
   */
  private void planBestBattleSet(
      final List<ProTerritory> attackOptions, final List<ProTerritory> removedBySelection) {
    final PlanningState start = planningState();
    final List<ProTerritory> candidates =
        determineTerritoriesToAttack(attackOptions, removedBySelection);
    if (findBattlesThatCrowdOutMore(candidates, attackOptions, Set.of()).isEmpty()) {
      planAttacks(attackOptions, removedBySelection);
      return;
    }
    final Set<ProTerritory> givenUp = findBattlesToGiveUp(start, candidates, attackOptions);
    chooseWithout(Set.of(), start, candidates, attackOptions, removedBySelection);
    final List<Territory> rulesChoice = getTerritories(attackOptions);
    planAttacks(attackOptions, removedBySelection);
    if (givenUp.isEmpty()) {
      return;
    }
    final long planStart = System.nanoTime();
    final double rulesWorth = totalValueOfAttacksMade(attackOptions);
    chooseWithout(givenUp, start, candidates, attackOptions, removedBySelection);
    final List<Territory> otherChoice = getTerritories(attackOptions);
    planAttacks(attackOptions, removedBySelection);
    final double otherWorth = totalValueOfAttacksMade(attackOptions);
    if (otherWorth <= rulesWorth) {
      chooseWithout(Set.of(), start, candidates, attackOptions, removedBySelection);
      planAttacks(attackOptions, removedBySelection);
    }
    ProLogger.info(
        String.format(
            "Battle sets: planned attacks are worth %.1f with %s, %.1f with the rules' %s: %s,"
                + " %d ms",
            otherWorth,
            otherChoice,
            rulesWorth,
            rulesChoice,
            otherWorth > rulesWorth ? "changed" : "kept the rules' choice",
            Duration.ofNanos(System.nanoTime() - planStart).toMillis()));
  }

  /**
   * Chooses battles as the rules do when {@code excluded} aren't candidates. Each choice starts
   * from {@code start}, so none builds on the units another assigned or the wins it recorded.
   *
   * @param chosen replaced by the battles kept
   * @param removed replaced by the candidates that weren't, {@code excluded} among them
   */
  private void chooseWithout(
      final Set<ProTerritory> excluded,
      final PlanningState start,
      final List<ProTerritory> candidates,
      final List<ProTerritory> chosen,
      final List<ProTerritory> removed) {
    restore(start);
    chosen.clear();
    candidates.stream().filter(candidate -> !excluded.contains(candidate)).forEach(chosen::add);
    removed.clear();
    keepAttacksThatFit(chosen, removed);
    removed.addAll(excluded);
  }

  /** What choosing battles and planning them changes that the next choice or plan reads. */
  private record PlanningState(
      Map<Unit, Set<Territory>> moveOptions,
      ProOtherMoveOptions enemyAttackOptions,
      Map<ProTransport, Map<Territory, Set<Territory>>> landings,
      Map<ProTerritory, BattleFacts> battles) {}

  /** What a choice or a plan records about one battle. */
  private record BattleFacts(
      double strengthEstimate,
      boolean canAttack,
      boolean canHold,
      List<Unit> maxEnemyUnits,
      Set<Unit> maxEnemyBombardUnits) {}

  private PlanningState planningState() {
    final Map<ProTerritory, BattleFacts> battles = new HashMap<>();
    for (final ProTerritory patd : territoryManager.getAttackOptions().getTerritoryMap().values()) {
      battles.put(
          patd,
          new BattleFacts(
              patd.getStrengthEstimate(),
              patd.isCanAttack(),
              patd.isCanHold(),
              patd.getMaxEnemyUnits(),
              patd.getMaxEnemyBombardUnits()));
    }
    final Map<ProTransport, Map<Territory, Set<Territory>>> landings = new HashMap<>();
    for (final ProTransport transport : territoryManager.getAttackOptions().getTransportList()) {
      landings.put(transport, new HashMap<>(transport.getTransportMap()));
    }
    return new PlanningState(
        new HashMap<>(territoryManager.getAttackOptions().getUnitMoveMap()),
        territoryManager.getEnemyAttackOptions(),
        landings,
        battles);
  }

  private void restore(final PlanningState state) {
    // A plan takes its guards out of the move options and finds the enemy's attacks anew
    territoryManager.getAttackOptions().getUnitMoveMap().putAll(state.moveOptions());
    territoryManager.setEnemyAttackOptions(state.enemyAttackOptions());
    // A plan that releases guards can leave the planes choosing among all attacks
    planesMayFillHeldLandFirst = false;
    // A plan takes the landings it calls off out of the transports' options
    state.landings().forEach((transport, landings) -> transport.getTransportMap().putAll(landings));
    state
        .battles()
        .forEach(
            (patd, facts) -> {
              patd.setStrengthEstimate(facts.strengthEstimate());
              patd.setCanAttack(facts.canAttack());
              patd.setCanHold(facts.canHold());
              patd.setMaxEnemyUnits(facts.maxEnemyUnits());
              patd.setMaxEnemyBombardUnits(facts.maxEnemyBombardUnits());
            });
  }

  /**
   * Keeps the territories that can be attacked together, by the rules.
   *
   * @return every territory that was tried, in that order
   */
  private List<ProTerritory> determineTerritoriesToAttack(
      final List<ProTerritory> prioritizedTerritories, final List<ProTerritory> removed) {

    ProLogger.info("Determine which territories to attack");
    if (proData.canLandBehindSeaBattle()) {
      promoteBlockedZonesBeforeLandings(prioritizedTerritories);
    }
    final List<ProTerritory> candidates = List.copyOf(prioritizedTerritories);
    keepAttacksThatFit(prioritizedTerritories, removed);
    return candidates;
  }

  /**
   * Keeps each territory, in order, that can be attacked beside those kept before it, and moves the
   * others to {@code removed}.
   */
  private void keepAttacksThatFit(
      final List<ProTerritory> prioritizedTerritories, final List<ProTerritory> removed) {

    // Assign units to territories by prioritization
    int numToAttack = Math.min(1, prioritizedTerritories.size());
    boolean haveRemovedAllAmphibTerritories = false;
    while (true) {
      final List<ProTerritory> territoriesToTryToAttack =
          prioritizedTerritories.subList(0, numToAttack);
      ProLogger.debug("Current number of territories: " + numToAttack);
      tryToAttackTerritories(territoriesToTryToAttack, List.of());

      // Determine whether to try more territories, remove a territory, or end
      if (allAttacksSucceed(territoriesToTryToAttack)) {
        for (final ProTerritory patd : territoriesToTryToAttack) {
          patd.setCanAttack(true);
          final double estimate =
              ProBattleUtils.estimateStrengthDifference(
                  patd.getTerritory(), patd.getUnits(), patd.getMaxEnemyDefenders(player));
          if (estimate < patd.getStrengthEstimate()) {
            patd.setStrengthEstimate(estimate);
          }
        }

        // If already used all transports then remove any remaining amphib territories
        if (!haveRemovedAllAmphibTerritories && territoryManager.haveUsedAllAttackTransports()) {
          final List<ProTerritory> amphibTerritoriesToRemove = new ArrayList<>();
          for (int i = numToAttack; i < prioritizedTerritories.size(); i++) {
            if (prioritizedTerritories.get(i).isNeedAmphibUnits()) {
              amphibTerritoriesToRemove.add(prioritizedTerritories.get(i));
              ProLogger.debug(
                  "Removing amphib territory since already used all transports: "
                      + prioritizedTerritories.get(i).getTerritory().getName());
            }
          }
          prioritizedTerritories.removeAll(amphibTerritoriesToRemove);
          removed.addAll(amphibTerritoriesToRemove);
          haveRemovedAllAmphibTerritories = true;
        }

        // Can attack all territories in list so end
        numToAttack++;
        if (numToAttack > prioritizedTerritories.size()) {
          break;
        }
      } else {
        ProLogger.debug(
            "Removing territory: "
                + prioritizedTerritories.get(numToAttack - 1).getTerritory().getName());
        removed.add(prioritizedTerritories.remove(numToAttack - 1));
        if (numToAttack > prioritizedTerritories.size()) {
          numToAttack--;
        }
      }
    }
    ProLogger.debug("Final number of territories: " + (numToAttack - 1));
  }

  /**
   * Looks for battles the rules kept that they do better without: when those aren't candidates, the
   * priorities of the battles chosen add up to more. It tries without one kept battle at a time,
   * gives up the one that gains most, and repeats from there.
   *
   * @return the battles to give up; none if no choice is worth more than {@code rulesChoice}
   */
  private Set<ProTerritory> findBattlesToGiveUp(
      final PlanningState start,
      final List<ProTerritory> candidates,
      final List<ProTerritory> rulesChoice) {
    final long startTime = System.nanoTime();
    final Set<ProTerritory> givenUp = new HashSet<>();
    List<ProTerritory> best = rulesChoice;
    int trials = 0;
    Optional<ProTerritory> bestToGiveUp = Optional.empty();
    do {
      bestToGiveUp.ifPresent(givenUp::add);
      bestToGiveUp = Optional.empty();
      for (final ProTerritory battle : findBattlesThatCrowdOutMore(candidates, best, givenUp)) {
        if (trials == battleSetTrials) {
          break;
        }
        trials++;
        final Set<ProTerritory> excluded = new HashSet<>(givenUp);
        excluded.add(battle);
        final List<ProTerritory> trial = new ArrayList<>();
        chooseWithout(excluded, start, candidates, trial, new ArrayList<>());
        ProLogger.debug(
            String.format(
                "Battle sets: without %s, %s are worth %.1f; best so far %.1f",
                battle.getTerritory().getName(),
                getTerritories(trial),
                totalValue(trial),
                totalValue(best)));
        if (totalValue(trial) > totalValue(best)) {
          best = List.copyOf(trial);
          bestToGiveUp = Optional.of(battle);
        }
      }
    } while (bestToGiveUp.isPresent());
    ProLogger.info(
        String.format(
            "Battle sets: %d of %d candidates, %d other sets tried in %d ms, %s",
            rulesChoice.size(),
            candidates.size(),
            trials,
            Duration.ofNanos(System.nanoTime() - startTime).toMillis(),
            givenUp.isEmpty() ? "none worth more" : "one worth more"));
    return givenUp;
  }

  /**
   * The kept battles worth choosing without: those that share units with later battles that were
   * left out and are worth more together, most promising first.
   */
  static List<ProTerritory> findBattlesThatCrowdOutMore(
      final List<ProTerritory> candidates,
      final List<ProTerritory> kept,
      final Set<ProTerritory> banned) {
    final Map<ProTerritory, Set<Unit>> reach = new HashMap<>();
    for (final ProTerritory candidate : candidates) {
      final Set<Unit> units = new HashSet<>(candidate.getMaxUnits());
      units.addAll(candidate.getMaxAmphibUnits());
      reach.put(candidate, units);
    }
    final Map<ProTerritory, Double> gain = new HashMap<>();
    for (final ProTerritory battle : kept) {
      final double worthOfOthers =
          candidates.stream()
              .skip(candidates.indexOf(battle) + 1)
              .filter(other -> !kept.contains(other) && !banned.contains(other))
              .filter(other -> reach.get(other).stream().anyMatch(reach.get(battle)::contains))
              .mapToDouble(ProTerritory::getValue)
              .sum();
      if (worthOfOthers > battle.getValue()) {
        gain.put(battle, worthOfOthers - battle.getValue());
      }
    }
    return kept.stream()
        .filter(gain::containsKey)
        .sorted(Comparator.comparingDouble((ProTerritory battle) -> -gain.get(battle)))
        .toList();
  }

  /** Whether every attack in {@code territories} wins with the units currently assigned to it. */
  private boolean allAttacksSucceed(final List<ProTerritory> territories) {
    boolean areSuccessful = true;
    for (final ProTerritory patd : territories) {
      final ProBattleResult result = getOrEstimateBattleResult(patd);
      ProLogger.trace(patd.getResultString() + " with attackers: " + patd.getUnits());
      final double estimate =
          ProBattleUtils.estimateStrengthDifference(
              patd.getTerritory(), patd.getUnits(), patd.getMaxEnemyDefenders(player));
      if (!patd.isStrafing()
          && estimate < patd.getStrengthEstimate()
          && capturesTooRarely(result)) {
        areSuccessful = false;
      }
    }
    return areSuccessful;
  }

  /** The battle result of {@code patd}, estimated first if its units changed since the last one. */
  private ProBattleResult getOrEstimateBattleResult(final ProTerritory patd) {
    if (patd.getBattleResult() == null) {
      patd.estimateBattleResult(calc, player);
    }
    return patd.getBattleResult();
  }

  /**
   * Whether an attack wins too rarely to plan. A win can still fail to capture; what that costs
   * shows in the attack's value.
   */
  private boolean capturesTooRarely(final ProBattleResult result) {
    return result.getWinPercentage() < proData.getMinWinPercentage()
        || !result.isHasLandUnitRemaining();
  }

  /**
   * Hard Beta's attack for a plane: the most valuable of {@code attacks} still short of a sure
   * capture, so a high-value attack gets every plane it needs before a marginal one gets any. Empty
   * when every attack is sure, and the caller falls back to the lowest-odds attack.
   */
  static Optional<ProTerritory> mostValuableUnsureAttack(
      final Collection<ProTerritory> attacks, final double sureCapturePercentage) {
    return attacks.stream()
        .filter(a -> a.getBattleResult().getCapturePercentage() < sureCapturePercentage)
        .max(Comparator.comparingDouble(ProTerritory::getValue));
  }

  /** Whether a plane can tip the attack on {@code t}: it has real defenders, no AA, no rout. */
  private boolean canAirTipAttack(final Territory t, final ProTerritory patd) {
    return hasDefendersWithoutAa(patd)
        && !ProBattleUtils.checkForOverwhelmingWin(
            t, patd.getUnits(), patd.getMaxEnemyDefenders(player));
  }

  private boolean hasDefendersWithoutAa(final ProTerritory patd) {
    final List<Unit> defenders = patd.getMaxEnemyDefenders(player);
    return defenders.stream().anyMatch(ProMatches.unitIsEnemyAndNotInfa(player))
        && defenders.stream().noneMatch(Matches.unitIsAaForAnything());
  }

  /**
   * Where a plane goes: Hard Beta's pick among {@code unsure}, else {@code lowestOdds}, the
   * lowest-odds attack the caller found. A strafe keeps the lowest-odds plane, since it fights only
   * a round or two.
   */
  private @Nullable Territory airTarget(
      final List<ProTerritory> unsure, final @Nullable Territory lowestOdds) {
    if (!proData.isBeta()
        || (lowestOdds != null
            && territoryManager
                .getAttackOptions()
                .getTerritoryMap()
                .get(lowestOdds)
                .isStrafing())) {
      return lowestOdds;
    }
    return mostValuableUnsureAttack(unsure, proData.getWinPercentage())
        .map(ProTerritory::getTerritory)
        .orElse(lowestOdds);
  }

  /**
   * Moves each plane that its attack wins without to the attack it improves most, or to none.
   * Planes are assigned before landings, so the landing can win an attack that already took them.
   */
  private void reassignSparePlanes(final List<ProTerritory> attacks) {
    final Map<Unit, Set<Territory>> unitMoveMap =
        territoryManager.getAttackOptions().getUnitMoveMap();
    final Map<Unit, List<ProTerritory>> otherAttacks = new LinkedHashMap<>();
    for (final ProTerritory from : attacks) {
      for (final Unit plane : CollectionUtils.getMatches(from.getUnits(), Matches.unitIsAir())) {
        if (from.isStrafing() || !winsWithout(from, List.of(plane))) {
          continue;
        }
        final Set<Territory> inReach = unitMoveMap.getOrDefault(plane, Set.of());
        otherAttacks.put(
            plane,
            CollectionUtils.getMatches(
                attacks,
                to ->
                    !to.equals(from)
                        && !to.isStrafing()
                        && inReach.contains(to.getTerritory())
                        && canAirTipAttack(to.getTerritory(), to)
                        && canAirSafelyLandAfterAttack(plane, to.getTerritory())));
      }
    }
    // Taking out a plane can make the next one needed, so those with another attack go first
    final List<Unit> planes = new ArrayList<>(otherAttacks.keySet());
    planes.sort(Comparator.comparingInt(plane -> -otherAttacks.get(plane).size()));
    for (final Unit plane : planes) {
      final ProTerritory from =
          attacks.stream().filter(a -> a.getUnits().contains(plane)).findAny().orElseThrow();
      if (!winsWithout(from, List.of(plane))) {
        continue;
      }
      from.getUnits().remove(plane);
      from.setBattleResult(null);
      final List<ProTerritory> candidates = otherAttacks.get(plane);
      candidates.add(from);
      final Optional<ProTerritory> to = mostImprovedAttack(plane, candidates);
      to.ifPresent(
          attack -> {
            attack.addUnit(plane);
            attack.setBattleResult(null);
          });
      ProLogger.debug(
          "Spare plane "
              + plane
              + " in "
              + from
              + " goes to "
              + to.map(ProTerritory::toString).orElse("no attack"));
    }
  }

  private boolean winsWithout(final ProTerritory patd, final Collection<Unit> planes) {
    final List<Unit> otherUnits = new ArrayList<>(patd.getUnits());
    otherUnits.removeAll(planes);
    final ProBattleResult without = simulateAttack(patd, otherUnits);
    return without.getWinPercentage() >= proData.getWinPercentage() && !capturesTooRarely(without);
  }

  /** The attack that {@code plane} improves most, if any by {@link #MIN_PLANE_GAIN}. */
  private Optional<ProTerritory> mostImprovedAttack(
      final Unit plane, final List<ProTerritory> attacks) {
    ProTerritory mostImproved = null;
    double maxGain = MIN_PLANE_GAIN;
    for (final ProTerritory patd : attacks) {
      if (patd.getBattleResult() == null) {
        patd.estimateBattleResult(calc, player);
      }
      final List<Unit> withPlane = new ArrayList<>(patd.getUnits());
      withPlane.add(plane);
      final ProBattleResult with = simulateAttack(patd, withPlane);
      final double gain = battleWorth(patd, with) - battleWorth(patd, patd.getBattleResult());
      ProLogger.trace(plane + " adds " + gain + " in " + patd);
      if (gain >= maxGain && !capturesTooRarely(with)) {
        maxGain = gain;
        mostImproved = patd;
      }
    }
    return Optional.ofNullable(mostImproved);
  }

  /** TUV swing plus, on land, the chance of the capture times what the territory is worth. */
  private double battleWorth(final ProTerritory patd, final ProBattleResult result) {
    final Territory t = patd.getTerritory();
    return result.getTuvSwing()
        + (t.isWater() ? 0 : tradedTerritoryWorth(t, data) * result.getCapturePercentage() / 100);
  }

  private ProBattleResult simulateAttack(final ProTerritory patd, final List<Unit> attackers) {
    return calc.estimateAttackBattleResults(
        proData,
        patd.getTerritory(),
        attackers,
        patd.getMaxEnemyDefenders(player),
        patd.getBombardTerritoryMap().keySet());
  }

  private boolean winsForSure(final ProTerritory patd) {
    return !patd.isStrafing()
        && patd.getBattleResult().getCapturePercentage() >= proData.getWinPercentage();
  }

  /**
   * Re-adds the amphibious attacks that {@link #determineTerritoriesToAttack} removed, once the
   * worth-it check has dropped an attack and freed its units. Each is kept only if every planned
   * attack, including it, still wins and is worth it. eg: a UK landing is removed because it takes
   * the air that a higher-priority Russia attack needs; Russia is then dropped as not worth it, so
   * the UK landing is tried again with the freed air and transport.
   */
  private void reAddRemovedAmphibAttacks(
      final List<ProTerritory> attackOptions,
      final List<ProTerritory> beforeWorthCheck,
      final List<ProTerritory> removedBySelection,
      final List<Unit> alreadyMovedUnits) {
    final List<ProTerritory> dropped = new ArrayList<>(beforeWorthCheck);
    dropped.removeAll(attackOptions);
    if (dropped.isEmpty()) {
      return;
    }
    final List<ProTerritory> candidates = new ArrayList<>();
    for (final ProTerritory patd : removedBySelection) {
      if (patd.isNeedAmphibUnits()
          && isValuableLanding(patd, proData.isBeta())
          && !patd.getTerritory().isWater()
          && !dropped.contains(patd)
          && !attackOptions.contains(patd)
          && !candidates.contains(patd)) {
        candidates.add(patd);
      }
    }
    if (candidates.isEmpty()) {
      return;
    }
    candidates.sort(Comparator.comparingDouble(ProTerritory::getValue).reversed());
    final List<ProTerritory> cleared = new ArrayList<>(beforeWorthCheck);
    for (final ProTerritory candidate : candidates) {
      final List<ProTerritory> trial = new ArrayList<>(attackOptions);
      trial.add(candidate);
      tryToAttackTerritories(trial, alreadyMovedUnits);
      if (candidate.getAmphibAttackMap().isEmpty() || !allAttacksSucceed(trial)) {
        continue;
      }
      // the enemy counter-attack options cover only the cleared territories and their unload
      // zones, so the worth-it check needs them refreshed for the candidate
      cleared.add(candidate);
      refreshEnemyAttackOptions(cleared);
      determineUnitsToAttackWith(trial, alreadyMovedUnits);
      if (trial.size() == attackOptions.size() + 1) {
        ProLogger.debug("Re-adding amphib territory: " + candidate.getTerritory().getName());
        attackOptions.add(candidate);
      } else {
        cleared.remove(candidate);
        refreshEnemyAttackOptions(cleared);
      }
    }
    // each trial reassigns every unit, so plan the final set again
    determineUnitsToAttackWith(attackOptions, alreadyMovedUnits);
  }

  /**
   * Finds the enemy counter-attack options against {@code attacks} and the sea zones their
   * transports unload from, then which of them can be held.
   */
  private void refreshEnemyAttackOptions(final List<ProTerritory> attacks) {
    final List<Territory> clearedTerritories = new ArrayList<>();
    final Set<Territory> possibleTransportTerritories = new HashSet<>();
    for (final ProTerritory patd : attacks) {
      clearedTerritories.add(patd.getTerritory());
      if (!patd.getAmphibAttackMap().isEmpty()) {
        possibleTransportTerritories.addAll(
            data.getMap().getNeighbors(patd.getTerritory(), Matches.territoryIsWater()));
      }
    }
    possibleTransportTerritories.addAll(clearedTerritories);
    territoryManager.populateEnemyAttackOptions(clearedTerritories, possibleTransportTerritories);
    determineTerritoriesThatCanBeHeld(attacks, clearedTerritories);
  }

  /**
   * Whether a landing is worth re-adding after it was removed, or worth fighting a sea battle to
   * reach: a target the combat move expects to hold, or an enemy capital or factory. A small
   * landing the enemy retakes next turn costs more than it gains. Hard Beta also requires a capital
   * or factory to pay off in TUV even if retaken.
   */
  static boolean isValuableLanding(final ProTerritory patd, final boolean beta) {
    return patd.isCanHold()
        || (isCapitalOrFactory(patd.getTerritory()) && (!beta || paysOffInTuv(patd)));
  }

  private static boolean isCapitalOrFactory(final Territory t) {
    return TerritoryAttachment.get(t).map(TerritoryAttachment::isCapital).orElse(false)
        || ProMatches.territoryHasInfraFactoryAndIsLand().test(t);
  }

  private static boolean paysOffInTuv(final ProTerritory patd) {
    return patd.getBattleResult() != null && patd.getBattleResult().getTuvSwing() > 0;
  }

  /**
   * Moves an enemy-held sea zone ahead of a valuable landing that transports can reach only by
   * unloading from that zone, so the sea battle is planned before the landing that needs it.
   */
  private void promoteBlockedZonesBeforeLandings(final List<ProTerritory> prioritizedTerritories) {
    final List<ProTransport> transports = territoryManager.getAttackOptions().getTransportList();
    for (int i = 0; i < prioritizedTerritories.size(); i++) {
      final ProTerritory patd = prioritizedTerritories.get(i);
      final Territory t = patd.getTerritory();
      if (t.isWater()) {
        continue;
      }
      final Set<Territory> blockedZones = new LinkedHashSet<>();
      boolean hasClearZone = false;
      for (final ProTransport pt : transports) {
        if (!pt.getTransportMap().containsKey(t)) {
          continue;
        }
        for (final Territory z : data.getMap().getNeighbors(t, Matches.territoryIsWater())) {
          if (!pt.getSeaTransportMap().containsKey(z)) {
            continue;
          }
          if (pt.getBlockedSeaTerritories().contains(z)) {
            blockedZones.add(z);
          } else {
            hasClearZone = true;
          }
        }
      }
      if (hasClearZone || blockedZones.isEmpty() || !isValuableLanding(patd, proData.isBeta())) {
        continue;
      }
      for (final Territory z : blockedZones) {
        for (int j = i + 1; j < prioritizedTerritories.size(); j++) {
          if (prioritizedTerritories.get(j).getTerritory().equals(z)) {
            prioritizedTerritories.add(i, prioritizedTerritories.remove(j));
            ProLogger.debug("Attack " + z.getName() + " before landing in " + t.getName());
            i++;
            break;
          }
        }
      }
    }
  }

  /**
   * Whether the transport can unload into the target from an enemy-free zone, or from an enemy-held
   * zone the combat move wins (only for a valuable landing).
   */
  private boolean hasUsableUnloadZone(
      final ProTransport pt,
      final ProTerritory patd,
      final List<ProTerritory> prioritizedTerritories) {
    if (pt.getBlockedSeaTerritories().isEmpty()) {
      return true;
    }
    for (final Territory z :
        data.getMap().getNeighbors(patd.getTerritory(), Matches.territoryIsWater())) {
      if (pt.getSeaTransportMap().containsKey(z)
          && (!pt.getBlockedSeaTerritories().contains(z)
              || (isWinningSeaBattle(z, prioritizedTerritories)
                  && isValuableLanding(patd, proData.isBeta())))) {
        return true;
      }
    }
    return false;
  }

  /** Whether the sea zone is a planned attack that wins at least winPercentage. */
  private boolean isWinningSeaBattle(
      final Territory z, final List<ProTerritory> prioritizedTerritories) {
    final ProTerritory zone = territoryManager.getAttackOptions().getTerritoryMap().get(z);
    if (zone == null || !prioritizedTerritories.contains(zone) || zone.getUnits().isEmpty()) {
      return false;
    }
    final ProBattleResult result = getOrEstimateBattleResult(zone);
    return result.getWinPercentage() >= proData.getWinPercentage()
        && result.isHasLandUnitRemaining();
  }

  /**
   * Drops a landing whose transports would end in an enemy-held sea zone that the final plan no
   * longer attacks (eg: the sea battle was removed to keep the capital safe).
   */
  private void dropLandingsBehindUnfoughtZones() {
    final Map<Territory, ProTerritory> attackMap =
        territoryManager.getAttackOptions().getTerritoryMap();
    final Predicate<Territory> clear = ProMatches.territoryCanMoveSeaUnitsThrough(player, true);
    for (final ProTerritory patd : attackMap.values()) {
      if (patd.getTerritory().isWater() || patd.getAmphibAttackMap().isEmpty()) {
        continue;
      }
      for (final Territory z : patd.getTransportTerritoryMap().values()) {
        final ProTerritory zone = attackMap.get(z);
        if (z.isWater() && !clear.test(z) && (zone == null || zone.getUnits().isEmpty())) {
          ProLogger.debug(
              "Dropping landing in "
                  + patd.getTerritory().getName()
                  + ", "
                  + z.getName()
                  + " is not attacked");
          patd.getUnits().clear();
          patd.getAmphibAttackMap().clear();
          patd.getBombardTerritoryMap().clear();
          patd.getTransportTerritoryMap().clear();
          break;
        }
      }
    }
  }

  /**
   * Drops a landing whose transports would unload from a sea zone holding enemy subs and none of
   * our warships: under "Submarines Prevent Unescorted Amphibious Assaults" the move delegate
   * refuses the unload and the cargo is stranded at sea.
   */
  private void dropLandingsBlockedByEnemySubs() {
    final Map<Territory, ProTerritory> attackMap =
        territoryManager.getAttackOptions().getTerritoryMap();
    for (final ProTerritory landing : findLandingsBlockedByEnemySubs(player, attackMap)) {
      ProLogger.debug(
          "Dropping landing in "
              + landing.getTerritory().getName()
              + ", enemy subs would block the unload");
      landing.getUnits().clear();
      landing.getAmphibAttackMap().clear();
      landing.getBombardTerritoryMap().clear();
      landing.getTransportTerritoryMap().clear();
    }
  }

  /** Returns the planned landings in {@code attackMap} that a sub-blocked unload would strand. */
  @VisibleForTesting
  static List<ProTerritory> findLandingsBlockedByEnemySubs(
      final GamePlayer player, final Map<Territory, ProTerritory> attackMap) {
    return attackMap.values().stream()
        .filter(patd -> !patd.getTerritory().isWater() && !patd.getAmphibAttackMap().isEmpty())
        .filter(
            patd ->
                patd.getTransportTerritoryMap().values().stream()
                    .anyMatch(
                        z -> {
                          final ProTerritory zone = attackMap.get(z);
                          return isUnloadBlockedByEnemySubs(
                              player,
                              patd.getTerritory(),
                              z,
                              zone == null ? List.of() : zone.getUnits());
                        }))
        .collect(Collectors.toList());
  }

  /**
   * Mirrors the sub check of {@code MoveValidator} for unloading transports in {@code zone} onto
   * {@code landing} during combat move. Warships of {@code player} that move into the zone first
   * count as escorts.
   */
  static boolean isUnloadBlockedByEnemySubs(
      final GamePlayer player,
      final Territory landing,
      final Territory zone,
      final Collection<Unit> unitsMovingToZone) {
    if (!Properties.getSubmarinesPreventUnescortedAmphibiousAssaults(
        player.getData().getProperties())) {
      return false;
    }
    final boolean isAssault =
        Matches.territoryHasEnemyUnits(player).test(landing)
            || Matches.isTerritoryEnemyAndNotUnownedWater(player).test(landing);
    final Predicate<Unit> escort =
        Matches.unitIsOwnedBy(player)
            .and(Matches.unitIsSea())
            .and(Matches.unitIsNotSeaTransportButCouldBeCombatSeaTransport());
    return isAssault
        && zone.anyUnitsMatch(
            Matches.unitIsEnemyOf(player).and(Matches.unitCanBeMovedThroughByEnemies()))
        && !zone.anyUnitsMatch(escort)
        && unitsMovingToZone.stream().noneMatch(escort);
  }

  private void determineTerritoriesThatCanBeHeld(
      final List<ProTerritory> prioritizedTerritories, final List<Territory> clearedTerritories) {

    ProLogger.info("Check if we should try to hold attack territories");

    final ProOtherMoveOptions enemyAttackOptions = territoryManager.getEnemyAttackOptions();
    final Map<Territory, ProTerritory> attackMap =
        territoryManager.getAttackOptions().getTerritoryMap();

    // Determine which territories to try and hold
    final Set<Territory> territoriesToCheck = new HashSet<>();
    for (final ProTerritory patd : prioritizedTerritories) {
      final Territory t = patd.getTerritory();
      territoriesToCheck.add(t);
      final List<Unit> nonAirAttackers =
          CollectionUtils.getMatches(patd.getMaxUnits(), Matches.unitIsNotAir());
      for (final Unit u : nonAirAttackers) {
        territoriesToCheck.add(proData.getUnitTerritory(u));
      }
    }
    final Map<Territory, Double> territoryValueMap =
        ProTerritoryValueUtils.findTerritoryValues(
            proData, player, List.of(), clearedTerritories, territoriesToCheck);
    for (final ProTerritory patd : prioritizedTerritories) {
      final Territory t = patd.getTerritory();

      // If strafing then can't hold
      if (patd.isStrafing()) {
        patd.setCanHold(false);
        ProLogger.debug(t + ", strafing so CanHold=false");
        continue;
      }

      // Set max enemy attackers
      final ProTerritory enemyAttackMax = enemyAttackOptions.getMax(t);
      if (enemyAttackMax != null) {
        final Set<Unit> enemyAttackingUnits = new HashSet<>(enemyAttackMax.getMaxUnits());
        enemyAttackingUnits.addAll(enemyAttackMax.getMaxAmphibUnits());
        patd.setMaxEnemyUnits(enemyAttackingUnits);
        patd.setMaxEnemyBombardUnits(enemyAttackMax.getMaxBombardUnits());
      }

      // Add strategic value for factories
      int isFactory = 0;
      if (ProMatches.territoryHasInfraFactoryAndIsLand().test(t)) {
        isFactory = 1;
      }

      // Determine whether its worth trying to hold territory
      double totalValue = 0.0;
      final List<Unit> nonAirAttackers =
          CollectionUtils.getMatches(patd.getMaxUnits(), Matches.unitIsNotAir());
      for (final Unit u : nonAirAttackers) {
        totalValue += territoryValueMap.get(proData.getUnitTerritory(u));
      }
      final double averageValue = totalValue / nonAirAttackers.size() * 0.75;
      final double territoryValue = territoryValueMap.get(t) * (1 + 4.0 * isFactory);
      if (!t.isWater() && territoryValue < averageValue) {
        attackMap.get(t).setCanHold(false);
        ProLogger.debug(
            t
                + ", CanHold=false, value="
                + territoryValueMap.get(t)
                + ", averageAttackFromValue="
                + averageValue);
        continue;
      }
      if (enemyAttackOptions.getMax(t) != null) {

        // Find max remaining defenders
        final Set<Unit> attackingUnits = new HashSet<>(patd.getMaxUnits());
        attackingUnits.addAll(patd.getMaxAmphibUnits());
        final ProBattleResult result =
            calc.estimateAttackBattleResults(
                proData,
                t,
                attackingUnits,
                patd.getMaxEnemyDefenders(player),
                patd.getMaxBombardUnits());
        final List<Unit> remainingUnitsToDefendWith =
            CollectionUtils.getMatches(
                result.getAverageAttackersRemaining(), Matches.unitIsAir().negate());
        ProLogger.debug(
            t
                + ", value="
                + territoryValueMap.get(t)
                + ", averageAttackFromValue="
                + averageValue
                + ", MyAttackers="
                + attackingUnits.size()
                + ", RemainingUnits="
                + remainingUnitsToDefendWith.size());

        // Determine counter-attack results to see if I can hold it
        final ProBattleResult result2 =
            calc.calculateBattleResults(proData, patd, remainingUnitsToDefendWith);
        final boolean canHold = canHoldAgainstCounterAttack(t, result2);
        patd.setCanHold(canHold);
        ProLogger.debug(
            t
                + ", CanHold="
                + canHold
                + ", MyDefenders="
                + remainingUnitsToDefendWith.size()
                + ", EnemyAttackers="
                + patd.getMaxEnemyUnits().size()
                + ", win%="
                + result2.getWinPercentage()
                + ", EnemyTUVSwing="
                + result2.getTuvSwing()
                + ", hasLandUnitRemaining="
                + result2.isHasLandUnitRemaining());
      } else {
        attackMap.get(t).setCanHold(true);
        ProLogger.debug(
            t
                + ", CanHold=true since no enemy counter attackers, value="
                + territoryValueMap.get(t)
                + ", averageAttackFromValue="
                + averageValue);
      }
    }
  }

  /** The enemy threat an attack on {@code t} removes when it wins, times the odds; 0 for Hard. */
  private double findExpectedThreatRelief(final Territory t, final ProBattleResult result) {
    if (!proData.isBeta() || ProUtils.isNeutralLand(t)) {
      return 0;
    }
    final double relief =
        ProThreatUtils.findThreatRelief(
                proData, player, t, t.getMatches(ProMatches.unitIsEnemyAndNotInfa(player)))
            * result.getWinPercentage()
            / 100;
    ProLogger.debug(t.getName() + ", threatRelief=" + relief);
    return relief;
  }

  private void removeTerritoriesThatArentWorthAttacking(
      final List<ProTerritory> prioritizedTerritories) {
    ProLogger.info("Remove territories that aren't worth attacking");

    final ProOtherMoveOptions enemyAttackOptions = territoryManager.getEnemyAttackOptions();

    // Loop through all prioritized territories
    for (final Iterator<ProTerritory> it = prioritizedTerritories.iterator(); it.hasNext(); ) {
      final ProTerritory patd = it.next();
      final Territory t = patd.getTerritory();
      ProLogger.debug(
          "Checking territory="
              + patd.getTerritory().getName()
              + " with isAmphib="
              + patd.isNeedAmphibUnits());

      // Remove empty convoy zones that can't be held
      if (!patd.isCanHold()
          && enemyAttackOptions.getMax(t) != null
          && t.isWater()
          && !t.anyUnitsMatch(Matches.enemyUnit(player))) {
        ProLogger.debug(
            "Removing convoy zone that can't be held: "
                + t.getName()
                + ", enemyAttackers="
                + summarizeUnits(enemyAttackOptions.getMax(t).getMaxUnits()));
        it.remove();
        continue;
      }

      // Remove neutral and low value amphib land territories that can't be held
      final boolean isNeutral = ProUtils.isNeutralLand(t);
      final double strengthDifference =
          ProBattleUtils.estimateStrengthDifference(
              t, patd.getMaxUnits(), patd.getMaxEnemyDefenders(player));
      if (!patd.isCanHold() && enemyAttackOptions.getMax(t) != null && !t.isWater()) {
        if (isNeutral && strengthDifference <= 500) {

          // Remove neutral territories that can't be held and don't have overwhelming attack
          // strength
          ProLogger.debug(
              "Removing neutral territory that can't be held: "
                  + t.getName()
                  + ", enemyAttackers="
                  + summarizeUnits(enemyAttackOptions.getMax(t).getMaxUnits())
                  + ", enemyAmphibAttackers="
                  + summarizeUnits(enemyAttackOptions.getMax(t).getMaxAmphibUnits())
                  + ", strengthDifference="
                  + strengthDifference);
          it.remove();
          continue;
        } else if (patd.isNeedAmphibUnits() && patd.getValue() < 2) {

          // Remove amphib territories that aren't worth attacking
          ProLogger.debug(
              "Removing low value amphib territory that can't be held: "
                  + t.getName()
                  + ", enemyAttackers="
                  + summarizeUnits(enemyAttackOptions.getMax(t).getMaxUnits())
                  + ", enemyAmphibAttackers="
                  + summarizeUnits(enemyAttackOptions.getMax(t).getMaxAmphibUnits()));
          it.remove();
          continue;
        }
      }
      // Remove neutral territories where attackers are adjacent to enemy territories that aren't
      // being attacked
      if (isNeutral && !t.isWater() && strengthDifference <= 500) {

        // Get list of territories I'm attacking
        final List<Territory> prioritizedTerritoryList = getTerritories(prioritizedTerritories);

        // Find all territories units are attacking from that are adjacent to territory
        final Set<Territory> attackFromTerritories = new HashSet<>();
        for (final Unit u : patd.getMaxUnits()) {
          attackFromTerritories.add(proData.getUnitTerritory(u));
        }
        attackFromTerritories.retainAll(data.getMap().getNeighbors(t));

        // Determine if any of the attacking from territories has enemy neighbors that aren't being
        // attacked
        // Note: Use territoryIsEnemyNotNeutralLand(), not territoryIsEnemyNotPassiveNeutralLand()
        // so that the neutrality check is consistent with logic for isNeutral.
        Predicate<Territory> enemyTerritory = ProMatches.territoryIsEnemyNotNeutralLand(player);
        Territory attackFromTerritoryWithEnemyNeighbors =
            attackFromTerritories.stream()
                .filter(
                    attackFromTerritory -> {
                      final Set<Territory> enemyNeighbors =
                          data.getMap().getNeighbors(attackFromTerritory, enemyTerritory);
                      return !prioritizedTerritoryList.containsAll(enemyNeighbors);
                    })
                .findAny()
                .orElse(null);
        if (attackFromTerritoryWithEnemyNeighbors != null) {
          ProLogger.debug(
              "Removing neutral territory that has attackers that are adjacent to enemies: "
                  + t.getName()
                  + ", attackFromTerritory="
                  + attackFromTerritoryWithEnemyNeighbors);
          it.remove();
        }
      }
    }
  }

  private List<Unit> moveOneDefenderToLandTerritoriesBorderingEnemy(
      final List<ProTerritory> prioritizedTerritories) {

    ProLogger.info("Determine which territories to defend with one land unit");

    final Map<Unit, Set<Territory>> unitMoveMap =
        territoryManager.getAttackOptions().getUnitMoveMap();

    // Get list of territories to attack
    final List<Territory> territoriesToAttack = getTerritories(prioritizedTerritories);

    // Find land territories without units and adjacent to enemy land units
    final List<Unit> alreadyMovedUnits = new ArrayList<>();
    for (final Territory t : proData.getMyUnitTerritories()) {
      final boolean hasAlliedLandUnits =
          t.anyUnitsMatch(ProMatches.unitCantBeMovedAndIsAlliedDefenderAndNotInfra(player, t));
      final Set<Territory> enemyNeighbors =
          data.getMap()
              .getNeighbors(
                  t,
                  Matches.territoryIsEnemyNonNeutralAndHasEnemyUnitMatching(
                      player,
                      Matches.unitIsLand()
                          .and(Matches.unitIsNotInfrastructure())
                          .and(Matches.unitCanMove())));
      enemyNeighbors.removeAll(territoriesToAttack);
      if (!t.isWater() && !hasAlliedLandUnits && !enemyNeighbors.isEmpty()) {
        int minCost = Integer.MAX_VALUE;
        Unit minUnit = null;
        for (final Unit u :
            t.getMatches(Matches.unitIsOwnedBy(player).and(Matches.unitIsNotInfrastructure()))) {
          if (proData.getUnitValue(u.getType()) < minCost) {
            minCost = proData.getUnitValue(u.getType());
            minUnit = u;
          }
        }
        if (minUnit != null) {
          unitMoveMap.remove(minUnit);
          alreadyMovedUnits.add(minUnit);
          ProLogger.debug(t + ", added one land unit: " + minUnit);
        }
      }
    }
    return alreadyMovedUnits;
  }

  /**
   * Plans again without the {@code guards}, and keeps the plan whose attacks are worth most
   * together, with planes going to land I can't hold first or not, less the territories that
   * attacking guards leave open and no unit behind them can fill. eg: Russia needs the infantry in
   * Karelia and Eastern Ukraine to attack both Baltic States and Ukraine, and Moscow's infantry can
   * fill in; Japan opens Burma to take Yunnan and its fighter.
   *
   * @return the units still held back as guards
   */
  private List<Unit> releaseGuardsThatCostAnAttack(
      final List<ProTerritory> attackOptions,
      final List<ProTerritory> beforeWorthCheck,
      final List<Unit> guards,
      final Map<Unit, Set<Territory>> moveOptionsBeforeGuards) {
    List<ProTerritory> best = List.copyOf(attackOptions);
    double bestWorth = totalWorth(best);
    List<Unit> bestKept = guards;
    boolean bestFillsHeldLandFirst = false;
    final List<Unit> kept = new ArrayList<>();
    final Set<Unit> irreplaceable = new LinkedHashSet<>();
    do {
      irreplaceable.clear();
      holdBack(kept, guards, moveOptionsBeforeGuards);
      for (final boolean heldLandFirst : List.of(false, true)) {
        planesMayFillHeldLandFirst = heldLandFirst;
        final List<ProTerritory> trial = new ArrayList<>(beforeWorthCheck);
        determineUnitsToAttackWith(trial, kept);
        final List<Unit> leavingOpen = findAttackingGuardsWithoutReplacement(guards);
        irreplaceable.addAll(leavingOpen);
        final double worth = totalWorth(trial) - costOfLeavingOpen(leavingOpen);
        if (worth > bestWorth) {
          best = trial;
          bestWorth = worth;
          bestKept = List.copyOf(kept);
          bestFillsHeldLandFirst = heldLandFirst;
          ProLogger.debug("Released guards to save an attack, still held: " + kept);
        }
      }
      // One at a time, since holding back one guard can leave the others without an attack
      irreplaceable.stream()
          .max(
              Comparator.comparingDouble(
                  guard -> costOfLeavingOpen(proData.getUnitTerritory(guard))))
          .ifPresent(kept::add);
    } while (!irreplaceable.isEmpty());

    planesMayFillHeldLandFirst = bestFillsHeldLandFirst;
    holdBack(bestKept, guards, moveOptionsBeforeGuards);
    attackOptions.clear();
    attackOptions.addAll(best);
    determineUnitsToAttackWith(attackOptions, bestKept);
    return bestKept;
  }

  /** Lets all {@code guards} attack but the {@code kept} ones. */
  private void holdBack(
      final List<Unit> kept,
      final List<Unit> guards,
      final Map<Unit, Set<Territory>> moveOptionsBeforeGuards) {
    final Map<Unit, Set<Territory>> unitMoveMap =
        territoryManager.getAttackOptions().getUnitMoveMap();
    for (final Unit guard : guards) {
      if (kept.contains(guard)) {
        unitMoveMap.remove(guard);
      } else if (moveOptionsBeforeGuards.containsKey(guard)) {
        unitMoveMap.put(guard, moveOptionsBeforeGuards.get(guard));
      }
    }
  }

  /**
   * What the planned {@code attacks} gain, less the land that {@code guards} in them leave open.
   */
  private double worthLessOpenLand(final List<ProTerritory> attacks, final List<Unit> guards) {
    return totalWorth(attacks) - costOfLeavingOpen(findAttackingGuardsWithoutReplacement(guards));
  }

  private double costOfLeavingOpen(final List<Unit> guards) {
    return guards.stream()
        .map(proData::getUnitTerritory)
        .mapToDouble(this::costOfLeavingOpen)
        .sum();
  }

  /** What the enemy gains by walking into {@code t}; a factory or capital always stays guarded. */
  private double costOfLeavingOpen(final Territory t) {
    return isCapitalOrFactory(t) ? Double.POSITIVE_INFINITY : tradedTerritoryWorth(t, data);
  }

  /**
   * Plans again without the least valuable attacks while a more valuable one is dropped, then
   * without each land attack in turn, and keeps the plan whose attacks are worth most together,
   * less the territories that attacking {@code guards} leave open. eg: Russia gives up Norway when
   * it needs those units to take an almost empty Berlin, or to win its other attacks for sure.
   */
  private void giveUpCheapAttacksForBetterOnes(
      final List<ProTerritory> attackOptions,
      final List<ProTerritory> beforeWorthCheck,
      final List<Unit> kept,
      final List<Unit> guards) {
    final ToDoubleFunction<List<ProTerritory>> planUnits =
        trial -> {
          determineUnitsToAttackWith(trial, kept);
          return worthLessOpenLand(trial, guards);
        };
    final List<ProTerritory> candidates = new ArrayList<>(beforeWorthCheck);
    List<ProTerritory> best = List.copyOf(attackOptions);
    double bestWorth = worthLessOpenLand(best, guards);
    Optional<ProTerritory> cheapest = findCheapestAttackBelowADroppedOne(candidates, best);
    while (cheapest.isPresent()) {
      candidates.remove(cheapest.get());
      final List<ProTerritory> trial = new ArrayList<>(candidates);
      final double worth = planUnits.applyAsDouble(trial);
      if (worth > bestWorth) {
        ProLogger.debug("Better attacks without " + cheapest.get().getTerritory().getName());
        best = trial;
        bestWorth = worth;
      }
      cheapest = findCheapestAttackBelowADroppedOne(candidates, best);
    }
    best = leaveOutAttacksThatCostTheOthers(best, bestWorth, planUnits);
    attackOptions.clear();
    attackOptions.addAll(best);
    determineUnitsToAttackWith(attackOptions, kept);
  }

  /**
   * Leaves out each land attack, cheapest first, whose units gain more in the others. Sea attacks
   * stay: a landing may need them, which their own worth doesn't show.
   *
   * @param planUnits assigns units to the given attacks, may drop some, and returns their worth
   */
  static List<ProTerritory> leaveOutAttacksThatCostTheOthers(
      final List<ProTerritory> attacks,
      final double worthOfAll,
      final ToDoubleFunction<List<ProTerritory>> planUnits) {
    final List<ProTerritory> cheapestFirst =
        attacks.stream()
            .filter(attack -> !attack.getTerritory().isWater())
            .sorted(Comparator.comparingDouble(ProTerritory::getValue))
            .toList();
    List<ProTerritory> best = attacks;
    double bestWorth = worthOfAll;
    for (final ProTerritory attack : cheapestFirst) {
      final List<ProTerritory> trial = new ArrayList<>(best);
      trial.remove(attack);
      final double worth = planUnits.applyAsDouble(trial);
      if (worth > bestWorth) {
        ProLogger.debug("Others gain more without " + attack.getTerritory().getName());
        best = trial;
        bestWorth = worth;
      }
    }
    return best;
  }

  /**
   * Drops attacks that gain less than the enemy then gains from their planes, which can only land
   * where its next turn takes them, or from the ships they leave in the zone.
   *
   * @return the dropped attacks
   */
  private List<ProTerritory> dropAttacksThatCostTooMuch(
      final List<ProTerritory> attackOptions, final List<Unit> guards) {
    final List<ProTerritory> dropped = new ArrayList<>();
    Optional<ProTerritory> costly = findAttackThatCostsTooMuch(attackOptions);
    while (costly.isPresent()) {
      ProLogger.debug("Removing attack that costs more than it gains: " + costly.get());
      dropped.add(costly.get());
      attackOptions.remove(costly.get());
      determineUnitsToAttackWith(attackOptions, guards);
      costly = findAttackThatCostsTooMuch(attackOptions);
    }
    return dropped;
  }

  /**
   * Plans the attacks from before some were left out again, without the {@code dropped} ones they
   * may have been left out for, and keeps that plan if its attacks are worth more together.
   */
  private void planAgainWithoutDroppedOnes(
      final List<ProTerritory> attackOptions,
      final List<ProTerritory> beforeLeavingOut,
      final List<ProTerritory> dropped,
      final List<Unit> kept,
      final List<Unit> guards) {
    final double worth = worthLessOpenLand(attackOptions, guards);
    final List<ProTerritory> trial = new ArrayList<>(beforeLeavingOut);
    trial.removeAll(dropped);
    determineUnitsToAttackWith(trial, kept);
    dropAttacksThatCostTooMuch(trial, kept);
    if (worthLessOpenLand(trial, guards) > worth) {
      ProLogger.debug("Better attacks with those left out for a dropped one: " + trial);
      attackOptions.clear();
      attackOptions.addAll(trial);
    } else {
      determineUnitsToAttackWith(attackOptions, kept);
    }
  }

  private Optional<ProTerritory> findAttackThatCostsTooMuch(
      final List<ProTerritory> attackOptions) {
    return attackOptions.stream()
        .filter(attack -> !attack.isStrafing() && !clearsWayForLanding(attack, attackOptions))
        .filter(
            attack ->
                (priceAttack(attack, attack.getUnits(), false).loss() > 0
                        && findBestAttackers(attack, isByPlanesAlone(attack)).worth()
                            < MIN_PLANE_GAIN)
                    || costsItsShips(attack))
        .findFirst();
  }

  /**
   * Whether an attack has only planes to spare, so that {@link #spareExposedAttackers} asks for a
   * surer win than usual. Its ships, if any, are judged by {@link #costsItsShips}.
   */
  private boolean isByPlanesAlone(final ProTerritory attack) {
    return attack.getUnits().stream().allMatch(Matches.unitIsAir()) && canSpareShips(attack);
  }

  /**
   * Whether even the best force loses more in the enemy's reply than it gains, and more than the
   * enemy can gain from its ships anyway.
   */
  private boolean costsItsShips(final ProTerritory attack) {
    if (attack.getUnits().stream().noneMatch(Matches.unitIsSea()) || !canSpareShips(attack)) {
      return false;
    }
    final PricedAttack best = findBestAttackers(attack, true, MIN_WIN_WITHOUT_SHIPS);
    final double netLoss =
        findCounterAttackGain(attack, best.result()) - best.result().getTuvSwing();
    ProLogger.debug(
        String.format(
            "%s, tuvSwing=%s, netLoss=%s",
            attack.getTerritory(), best.result().getTuvSwing(), netLoss));
    return netLoss > 0 && netLoss > findEnemyGainWithoutAttack(attack, best.attackers());
  }

  /**
   * What the enemy can gain from the ships among {@code attackers} if they don't attack and each
   * fleet goes to the safest zone in its reach, with those of the {@code attackers} on its decks,
   * alone or with all idle ships that can meet it there.
   */
  private double findEnemyGainWithoutAttack(final ProTerritory attack, final List<Unit> attackers) {
    final Map<Territory, List<Unit>> fleets =
        attackers.stream()
            .filter(Matches.unitIsSea())
            .collect(Collectors.groupingBy(proData::getUnitTerritory));
    final Map<Territory, Set<Territory>> zonesInReach = new HashMap<>();
    fleets.forEach((from, ships) -> zonesInReach.put(from, findZonesInReach(from, ships)));
    final List<ProTerritory> otherAttacks =
        CollectionUtils.getMatches(
            territoryManager.getAttackOptions().getTerritoryMap().values(),
            other -> !other.equals(attack) && !other.getUnits().isEmpty());
    final ProTerritoryManager manager = new ProTerritoryManager(calc, proData);
    manager.populateEnemyAttackOptions(
        getTerritories(otherAttacks),
        zonesInReach.values().stream().flatMap(Set::stream).collect(Collectors.toSet()));
    fleets.forEach((from, ships) -> ships.addAll(findPlanesOnDeck(from, ships, attackers)));
    final Map<Territory, List<Unit>> idleFleets = findIdleFleets(attackers);
    final Map<Territory, Set<Territory>> idleZonesInReach = new HashMap<>();
    idleFleets.forEach((from, ships) -> idleZonesInReach.put(from, findZonesInReach(from, ships)));
    // The largest and not the sum, since the same enemy units can reach several fleets
    return fleets.entrySet().stream()
        .mapToDouble(
            fleet ->
                zonesInReach.get(fleet.getKey()).stream()
                    .mapToDouble(
                        zone -> {
                          final ProTerritory enemyAttack =
                              manager.getEnemyAttackOptions().getMax(zone);
                          final List<Unit> joined = new ArrayList<>(fleet.getValue());
                          idleFleets.forEach(
                              (from, ships) -> {
                                if (idleZonesInReach.get(from).contains(zone)) {
                                  joined.addAll(ships);
                                }
                              });
                          return Math.min(
                              findEnemyGain(enemyAttack, fleet.getValue()),
                              findEnemyGain(enemyAttack, joined));
                        })
                    .min()
                    .orElse(0))
        .max()
        .orElse(0);
  }

  private Set<Territory> findZonesInReach(final Territory from, final List<Unit> ships) {
    final int moves =
        ships.stream()
            .filter(Matches.unitIsSea())
            .mapToInt(ship -> ship.getMovementLeft().intValue())
            .min()
            .orElse(0);
    final Set<Territory> zones =
        new HashSet<>(
            data.getMap()
                .getNeighbors(from, moves, ProMatches.territoryCanMoveSeaUnits(player, false)));
    zones.add(from);
    return zones;
  }

  /** The player's ships that no attack uses, by zone, with the idle planes on their decks. */
  private Map<Territory, List<Unit>> findIdleFleets(final List<Unit> attackers) {
    final Set<Unit> used =
        findAttackingUnits(territoryManager.getAttackOptions().getTerritoryMap().values());
    used.addAll(attackers);
    final Map<Territory, List<Unit>> fleets = new HashMap<>();
    for (final Territory zone : data.getMap().getTerritories()) {
      final List<Unit> idle =
          zone.getMatches(Matches.unitIsOwnedBy(player).and(unit -> !used.contains(unit)));
      final List<Unit> ships = CollectionUtils.getMatches(idle, Matches.unitIsSea());
      if (!ships.isEmpty()) {
        ships.addAll(findPlanesOnDeck(zone, ships, idle));
        fleets.put(zone, ships);
      }
    }
    return fleets;
  }

  private List<Unit> findPlanesOnDeck(
      final Territory zone, final List<Unit> ships, final List<Unit> attackers) {
    final List<Unit> planes =
        CollectionUtils.getMatches(
            attackers,
            Matches.unitIsAir()
                .and(Matches.unitCanLandOnCarrier())
                .and(plane -> zone.equals(proData.getUnitTerritory(plane))));
    final List<Unit> together = new ArrayList<>(ships);
    together.addAll(planes);
    planes.removeAll(ProTransportUtils.getAirThatCantLandOnCarrier(player, zone, together));
    return planes;
  }

  private double findEnemyGain(final @Nullable ProTerritory enemyAttack, final List<Unit> fleet) {
    return enemyAttack == null
        ? 0
        : Math.max(
            0,
            calc.calculateBattleResults(
                    proData,
                    enemyAttack.getTerritory(),
                    enemyAttack.getMaxUnits(),
                    fleet,
                    List.of())
                .getTuvSwing());
  }

  /**
   * Leaves planes out that can't land safely, and ships that the enemy would sink after the battle,
   * if the attack is better without them or with idle units in their place.
   */
  private void spareExposedAttackers(final ProTerritory attack) {
    final PricedAttack best = findBestAttackers(attack, canSpareShips(attack));
    if (!best.attackers().equals(attack.getUnits())) {
      ProLogger.debug("Spares exposed attackers: " + attack + ", " + best.attackers());
      for (final ProTerritory other : findAttacksSharingUnits(attack, best.attackers())) {
        other.getUnits().removeAll(best.attackers());
        other.setBattleResult(null);
      }
      setAttackers(attack, best.attackers());
    }
  }

  private List<ProTerritory> findAttacksSharingUnits(
      final ProTerritory attack, final Collection<Unit> attackers) {
    return CollectionUtils.getMatches(
        territoryManager.getAttackOptions().getTerritoryMap().values(),
        other -> !other.equals(attack) && !Collections.disjoint(other.getUnits(), attackers));
  }

  /** Whether an attack's ships are only there to win the battle, and the enemy can reach them. */
  private boolean canSpareShips(final ProTerritory attack) {
    final Territory t = attack.getTerritory();
    return planeLandings != null
        && t.isWater()
        && !attack.getMaxEnemyUnits().isEmpty()
        && !ProMatches.territoryIsWaterAndAdjacentToOwnedFactory(player).test(t)
        && territoryManager.getAttackOptions().getTerritoryMap().values().stream()
            .noneMatch(landing -> landing.getTransportTerritoryMap().containsValue(t));
  }

  /**
   * An attack with what the enemy's turn is expected to cost its survivors, already off its worth.
   */
  private record PricedAttack(
      List<Unit> attackers, ProBattleResult result, double loss, double worth) {}

  private PricedAttack priceAttack(
      final ProTerritory attack, final List<Unit> attackers, final boolean countShips) {
    final ProBattleResult result =
        countShips
            ? calc.estimateAttackKeepingCarriers(
                proData,
                attack.getTerritory(),
                attackers,
                attack.getMaxEnemyDefenders(player),
                List.of())
            : simulateAttack(attack, attackers);
    final double loss =
        findLandingLoss(attack, attackers, result)
            + (countShips ? findCounterAttackGain(attack, result) : 0);
    return new PricedAttack(
        List.copyOf(attackers),
        result,
        loss,
        worthWithRelief(attack, result) - loss - findLossElsewhere(attack, attackers));
  }

  /** What other attacks are worth less because {@code attackers} takes planes from them. */
  private double findLossElsewhere(final ProTerritory attack, final List<Unit> attackers) {
    return findAttacksSharingUnits(attack, attackers).stream()
        .mapToDouble(
            other -> {
              final List<Unit> left = new ArrayList<>(other.getUnits());
              left.removeAll(attackers);
              return battleWorth(other, simulateAttack(other, other.getUnits()))
                  - battleWorth(other, simulateAttack(other, left));
            })
        .sum();
  }

  /** What the enemy gains from the ships left in the zone and the planes on their decks. */
  private double findCounterAttackGain(final ProTerritory attack, final ProBattleResult result) {
    final List<Unit> leftThere = new ArrayList<>(result.getAverageAttackersRemaining());
    leftThere.removeIf(Matches.unitIsAir().and(Matches.unitCanLandOnCarrier().negate()));
    leftThere.removeAll(
        ProTransportUtils.getAirThatCantLandOnCarrier(player, attack.getTerritory(), leftThere));
    return leftThere.isEmpty()
        ? 0
        : Math.max(0, calc.calculateBattleResults(proData, attack, leftThere).getTuvSwing());
  }

  private double findLandingLoss(
      final ProTerritory attack, final List<Unit> attackers, final ProBattleResult result) {
    return planeLandings == null
        ? 0
        : planeLandings.findLoss(
            result.getAverageAttackersRemaining(),
            attack.getTerritory(),
            findMovedUnits(attack, attackers));
  }

  /** All units that move if {@code attack} is made with {@code attackers}. */
  private Set<Unit> findMovedUnits(final ProTerritory attack, final List<Unit> attackers) {
    final Set<Unit> moved =
        findAttackingUnits(territoryManager.getAttackOptions().getTerritoryMap().values());
    attack.getUnits().forEach(moved::remove);
    moved.addAll(attackers);
    return moved;
  }

  /**
   * Leaves out planes that can't land safely, and with {@code spareShips} also ships, or swaps them
   * for idle or spare planes, while that pays off.
   */
  private PricedAttack findBestAttackers(final ProTerritory attack, final boolean spareShips) {
    return findBestAttackers(attack, spareShips, proData.getMinWinPercentage());
  }

  private PricedAttack findBestAttackers(
      final ProTerritory attack, final boolean spareShips, final double minWinPercentage) {
    PricedAttack best = priceAttack(attack, attack.getUnits(), spareShips);
    if (best.loss() > 0) {
      ProLogger.debug(
          attack.getTerritory()
              + ", worth "
              + best.worth()
              + " after an expected loss on the enemy's turn of "
              + best.loss());
    }
    while (best.loss() > 0) {
      final double minWorth = best.worth() + MIN_PLANE_GAIN;
      final double minWin =
          Math.max(
              proData.getMinWinPercentage(),
              Math.min(minWinPercentage, best.result().getWinPercentage()));
      final Optional<PricedAttack> better =
          findOptionsWithOtherUnits(attack, best.attackers(), spareShips).stream()
              .map(attackers -> priceAttack(attack, attackers, spareShips))
              .filter(option -> option.result().getWinPercentage() >= minWin)
              .filter(option -> option.worth() > minWorth)
              .max(Comparator.comparingDouble(PricedAttack::worth));
      if (better.isEmpty()) {
        break;
      }
      best = better.get();
    }
    return best;
  }

  private static void setAttackers(final ProTerritory patd, final List<Unit> attackers) {
    patd.getUnits().clear();
    patd.addUnits(attackers);
    patd.setBattleResult(null);
  }

  private static List<Unit> with(final List<Unit> units, final Collection<Unit> added) {
    final List<Unit> result = new ArrayList<>(units);
    result.addAll(added);
    return result;
  }

  private static Collection<Unit> oneOfEachType(final Collection<Unit> units) {
    final Map<UnitType, Unit> byType = new LinkedHashMap<>();
    units.forEach(unit -> byType.putIfAbsent(unit.getType(), unit));
    return byType.values();
  }

  /** The planes that can attack {@code target} and that no attack uses. */
  private List<Unit> findIdlePlanes(final Territory target, final List<Unit> attackers) {
    final ProMyMoveOptions attackOptions = territoryManager.getAttackOptions();
    final Set<Unit> used = findAttackingUnits(attackOptions.getTerritoryMap().values());
    used.addAll(attackers);
    return attackOptions.getUnitMoveMap().entrySet().stream()
        .filter(options -> options.getValue().contains(target))
        .map(Map.Entry::getKey)
        .filter(Matches.unitIsAir())
        .filter(plane -> !used.contains(plane) && canAirSafelyLandAfterAttack(plane, target))
        .collect(Collectors.toList());
  }

  /** Planes that can replace ships: idle ones, and those that their own attack wins without. */
  private List<Unit> findPlanesToReplaceShips(
      final ProTerritory attack, final List<Unit> attackers) {
    final Territory t = attack.getTerritory();
    final ProMyMoveOptions attackOptions = territoryManager.getAttackOptions();
    final Collection<ProTerritory> attacks = attackOptions.getTerritoryMap().values();
    final Set<Unit> used = findAttackingUnits(attacks);
    return CollectionUtils.getMatches(
        attackOptions.getUnitMoveMap().keySet(),
        plane ->
            Matches.unitIsAir().test(plane)
                && !attackers.contains(plane)
                && attackOptions.getUnitMoveMap().get(plane).contains(t)
                && planeLandings.hasLandInReach(plane, t)
                && (used.contains(plane)
                    ? attacks.stream()
                        .anyMatch(
                            other ->
                                other.getUnits().contains(plane)
                                    && !other.equals(attack)
                                    && !other.isStrafing()
                                    && winsWithout(other, with(attackers, List.of(plane))))
                    : isOutsideCapital(plane)));
  }

  /** Planes in the capital stay: the check that it holds without the attackers counts them. */
  private boolean isOutsideCapital(final Unit plane) {
    return !proData.getUnitTerritory(plane).equals(proData.getMyCapital());
  }

  private List<List<Unit>> findOptionsWithOtherUnits(
      final ProTerritory attack, final List<Unit> attackers, final boolean spareShips) {
    final Territory t = attack.getTerritory();
    final Collection<Unit> idlePlanes =
        oneOfEachType(
            spareShips
                ? findPlanesToReplaceShips(attack, attackers)
                : CollectionUtils.getMatches(findIdlePlanes(t, attackers), this::isOutsideCapital));
    // Ships already in the zone can't stay out of the battle
    final Predicate<Unit> canBeLeftOut =
        Matches.unitIsAir()
            .or(
                unit ->
                    spareShips
                        && Matches.unitIsSea().test(unit)
                        && !proData.getUnitTerritory(unit).equals(t));
    final Collection<Unit> leftOut =
        CollectionUtils.getMatches(attackers, canBeLeftOut).stream()
            .collect(
                Collectors.toMap(
                    unit -> List.of(unit.getType(), proData.getUnitTerritory(unit)),
                    Function.identity(),
                    (first, second) -> first,
                    LinkedHashMap::new))
            .values();
    final List<List<Unit>> options = new ArrayList<>();
    for (final Unit unit : leftOut) {
      final List<Unit> without = new ArrayList<>(attackers);
      without.remove(unit);
      if (Matches.unitIsCarrier().test(unit) && !canLandWithout(attack, without)) {
        continue;
      }
      if (!without.isEmpty()) {
        options.add(without);
      }
      idlePlanes.forEach(idle -> options.add(with(without, List.of(idle))));
    }
    return options;
  }

  private boolean canLandWithout(final ProTerritory attack, final List<Unit> attackers) {
    return planeLandings.canAllLand(
        attackers, attack.getTerritory(), findMovedUnits(attack, attackers));
  }

  private boolean clearsWayForLanding(
      final ProTerritory seaAttack, final List<ProTerritory> attackOptions) {
    final Set<Territory> neighbors = data.getMap().getNeighbors(seaAttack.getTerritory());
    return attackOptions.stream()
        .anyMatch(
            attack ->
                !attack.getAmphibAttackMap().isEmpty()
                    && neighbors.contains(attack.getTerritory()));
  }

  /**
   * The least valuable of {@code candidates}, if one worth more is missing from {@code planned}.
   */
  static Optional<ProTerritory> findCheapestAttackBelowADroppedOne(
      final List<ProTerritory> candidates, final List<ProTerritory> planned) {
    final double bestDroppedValue =
        candidates.stream()
            .filter(attack -> !planned.contains(attack))
            .mapToDouble(ProTerritory::getValue)
            .max()
            .orElse(Double.NEGATIVE_INFINITY);
    return candidates.stream()
        .min(Comparator.comparingDouble(ProTerritory::getValue))
        .filter(attack -> attack.getValue() < bestDroppedValue);
  }

  /** What {@code attacks} are expected to gain with the units they have now. */
  private double totalWorth(final List<ProTerritory> attacks) {
    return attacks.stream()
        .mapToDouble(attack -> worthWithRelief(attack, getOrEstimateBattleResult(attack)))
        .sum();
  }

  private double worthWithRelief(final ProTerritory attack, final ProBattleResult result) {
    return battleWorth(attack, result) + findExpectedThreatRelief(attack.getTerritory(), result);
  }

  private static double totalValue(final List<ProTerritory> attacks) {
    return attacks.stream().mapToDouble(ProTerritory::getValue).sum();
  }

  /** The value of {@code attacks} without those a planning step left no units for. */
  @VisibleForTesting
  static double totalValueOfAttacksMade(final List<ProTerritory> attacks) {
    return totalValue(attacks.stream().filter(attack -> !attack.getUnits().isEmpty()).toList());
  }

  /** The guards whose attack leaves their territory empty with no idle land unit to refill it. */
  private List<Unit> findAttackingGuardsWithoutReplacement(final List<Unit> guards) {
    final Set<Unit> attacking = new HashSet<>();
    for (final ProTerritory patd : territoryManager.getAttackOptions().getTerritoryMap().values()) {
      attacking.addAll(patd.getUnits());
      attacking.addAll(patd.getAmphibAttackMap().keySet());
    }
    final Set<Territory> guarded = new HashSet<>();
    guards.forEach(guard -> guarded.add(proData.getUnitTerritory(guard)));
    final Predicate<Unit> isIdleLandUnit =
        Matches.unitIsOwnedBy(player)
            .and(Matches.unitIsLand())
            .and(Matches.unitIsNotInfrastructure())
            .and(Matches.unitCanMove())
            .and(u -> !attacking.contains(u));
    final Set<Unit> replacements = new HashSet<>();
    final List<Unit> irreplaceable = new ArrayList<>();
    for (final Unit guard : guards) {
      final Territory t = proData.getUnitTerritory(guard);
      if (!attacking.contains(guard) || t.anyUnitsMatch(isIdleLandUnit)) {
        continue;
      }
      final Optional<Unit> replacement =
          data
              .getMap()
              .getNeighbors(t, ProMatches.territoryCanMoveLandUnits(player, false))
              .stream()
              .filter(neighbor -> !guarded.contains(neighbor))
              .flatMap(neighbor -> neighbor.getMatches(isIdleLandUnit).stream())
              .filter(u -> !replacements.contains(u))
              .findFirst();
      replacement.ifPresentOrElse(replacements::add, () -> irreplaceable.add(guard));
    }
    return irreplaceable;
  }

  /**
   * Plans the attacks again with no transport sent to {@code exposedLandings}, so that it can land
   * its units elsewhere.
   */
  private void attackWithoutLandingIn(
      final Set<Territory> exposedLandings,
      final List<ProTerritory> attackOptions,
      final List<ProTerritory> beforeWorthCheck,
      final List<ProTerritory> removedBySelection,
      final List<Unit> alreadyMovedUnits) {
    territoryManager
        .getAttackOptions()
        .getTransportList()
        .forEach(transport -> transport.getTransportMap().keySet().removeAll(exposedLandings));
    determineUnitsToAttackWith(attackOptions, alreadyMovedUnits);
    reAddRemovedAmphibAttacks(
        attackOptions, beforeWorthCheck, removedBySelection, alreadyMovedUnits);
    ProMoveUtils.calculateAmphibRoutes(
        proData, player, territoryManager.getAttackOptions().getTerritoryMap(), true);
    refreshEnemyAttackOptions(attackOptions);
    // shortcut: a landing that only the new plan exposes is dropped, not planned again
    removeTerritoriesWhereTransportsAreExposed();
  }

  /** Returns the territories whose landing was removed. */
  private Set<Territory> removeTerritoriesWhereTransportsAreExposed() {

    ProLogger.info("Remove territories where transports are exposed");
    final Set<Territory> removed = new HashSet<>();

    final Map<Territory, ProTerritory> attackMap =
        territoryManager.getAttackOptions().getTerritoryMap();
    final ProOtherMoveOptions enemyAttackOptions = territoryManager.getEnemyAttackOptions();

    // Find maximum defenders for each transport territory
    final List<Territory> clearedTerritories =
        attackMap.entrySet().stream()
            .filter(e -> !e.getValue().getUnits().isEmpty())
            .map(Map.Entry::getKey)
            .collect(Collectors.toList());
    territoryManager.populateDefenseOptions(clearedTerritories);
    final Map<Territory, ProTerritory> defendMap =
        territoryManager.getDefendOptions().getTerritoryMap();

    // Remove units that have already attacked
    final Set<Unit> alreadyAttackedWithUnits = new HashSet<>();
    for (final ProTerritory t : attackMap.values()) {
      alreadyAttackedWithUnits.addAll(t.getUnits());
      alreadyAttackedWithUnits.addAll(t.getAmphibAttackMap().keySet());
    }
    for (final ProTerritory t : defendMap.values()) {
      t.getMaxUnits().removeAll(alreadyAttackedWithUnits);
    }

    // Loop through all prioritized territories
    for (final Map.Entry<Territory, ProTerritory> attackEntry : attackMap.entrySet()) {
      final Territory t = attackEntry.getKey();
      final ProTerritory patd = attackEntry.getValue();
      ProLogger.debug(
          "Checking territory="
              + patd.getTerritory().getName()
              + " with transport size="
              + patd.getTransportTerritoryMap().size());
      if (!patd.getTerritory().isWater() && !patd.getTransportTerritoryMap().isEmpty()) {

        // Find all transports and bombard units for each unload territory
        final Map<Territory, List<Unit>> territoryTransportAndBombardMap = new HashMap<>();
        for (final Map<Unit, Territory> unitZones :
            List.of(patd.getTransportTerritoryMap(), patd.getBombardTerritoryMap())) {
          unitZones.forEach(
              (unit, zone) ->
                  territoryTransportAndBombardMap
                      .computeIfAbsent(zone, key -> new ArrayList<>())
                      .add(unit));
        }

        if (proData.isBeta()) {
          final Optional<Territory> scrambledZone =
              territoryTransportAndBombardMap.entrySet().stream()
                  .filter(e -> isLostToScramble(t, e.getKey(), e.getValue()))
                  .map(Map.Entry::getKey)
                  .findAny();
          if (scrambledZone.isPresent()) {
            ProLogger.debug(
                "Removing amphib territory: "
                    + t
                    + ", scrambled air sinks its transports in "
                    + scrambledZone.get());
            patd.getUnits().clear();
            patd.getAmphibAttackMap().clear();
            patd.getBombardTerritoryMap().clear();
            continue;
          }
        }

        // Determine counter-attack results for each transport territory
        double enemyTuvSwing = 0.0;
        for (final Territory unloadTerritory : territoryTransportAndBombardMap.keySet()) {
          if (enemyAttackOptions.getMax(unloadTerritory) != null) {
            final Set<Unit> defenders =
                new HashSet<>(unloadTerritory.getMatches(ProMatches.unitIsAlliedNotOwned(player)));
            defenders.addAll(territoryTransportAndBombardMap.get(unloadTerritory));
            if (defendMap.get(unloadTerritory) != null) {
              defenders.addAll(defendMap.get(unloadTerritory).getMaxUnits());
            }
            if (proData.isBeta()) {
              defenders.removeAll(
                  ProTransportUtils.getAirThatCantLandOnCarrier(
                      player, unloadTerritory, List.copyOf(defenders)));
            }
            final Set<Unit> enemyAttackers =
                enemyAttackOptions.getMax(unloadTerritory).getMaxUnits();
            final ProBattleResult result =
                calc.calculateBattleResults(
                    proData, unloadTerritory, enemyAttackers, defenders, List.of());
            final ProBattleResult minResult =
                calc.calculateBattleResults(
                    proData,
                    unloadTerritory,
                    enemyAttackOptions.getMax(unloadTerritory).getMaxUnits(),
                    territoryTransportAndBombardMap.get(unloadTerritory),
                    List.of());
            final double minTuvSwing = Math.min(result.getTuvSwing(), minResult.getTuvSwing());
            if (minTuvSwing > 0) {
              enemyTuvSwing += minTuvSwing;
            }
            ProLogger.trace(
                unloadTerritory
                    + ", EnemyAttackers="
                    + enemyAttackers.size()
                    + ", MaxDefenders="
                    + defenders.size()
                    + ", MaxEnemyTUVSwing="
                    + result.getTuvSwing()
                    + ", MinDefenders="
                    + territoryTransportAndBombardMap.get(unloadTerritory).size()
                    + ", MinEnemyTUVSwing="
                    + minResult.getTuvSwing());
          } else {
            ProLogger.trace("Territory=" + unloadTerritory.getName() + " has no enemy attackers");
          }
        }

        // Determine whether its worth attacking
        final ProBattleResult result =
            calc.calculateBattleResults(
                proData,
                t,
                patd.getUnits(),
                patd.getMaxEnemyDefenders(player),
                patd.getBombardTerritoryMap().keySet());
        final int isCapital = isCapitalWorthTargeting(patd, player, data) ? 1 : 0;
        final double attackValue =
            result.getTuvSwing() + incomeFromLanding(patd) * (1 + 3.0 * isCapital);
        if (!patd.isStrafing() && (0.75 * enemyTuvSwing) > attackValue) {
          ProLogger.debug(
              "Removing amphib territory: "
                  + patd.getTerritory()
                  + ", enemyTUVSwing="
                  + enemyTuvSwing
                  + ", attackValue="
                  + attackValue);
          removed.add(t);
          patd.getUnits().clear();
          patd.getAmphibAttackMap().clear();
          patd.getBombardTerritoryMap().clear();
        } else {
          ProLogger.debug(
              "Keeping amphib territory: "
                  + patd.getTerritory()
                  + ", enemyTUVSwing="
                  + enemyTuvSwing
                  + ", attackValue="
                  + attackValue);
          if (proData.isBeta()) {
            keepGuardsOutOfBombardment(patd);
          }
        }
      }
    }
    return removed;
  }

  /**
   * Takes a ship out of a bombardment if its guns gain less there than the enemy gains because it
   * leaves the ships in its zone. The ships it would join may need it more than those it leaves.
   */
  private void keepGuardsOutOfBombardment(final ProTerritory landing) {
    for (final Map.Entry<Unit, Territory> bombard :
        Map.copyOf(landing.getBombardTerritoryMap()).entrySet()) {
      final Unit ship = bombard.getKey();
      final Territory home = proData.getUnitTerritory(ship);
      final Territory bombardFrom = bombard.getValue();
      if (home.equals(bombardFrom)) {
        continue;
      }
      final double valueWithGuns = findLandingValue(landing, Set.of(home, bombardFrom));
      landing.getBombardTerritoryMap().remove(ship);
      final double valueWithGuard = findLandingValue(landing, Set.of(home, bombardFrom));
      ProLogger.debug(
          String.format(
              "%s bombards %s: value=%s, value if it guards %s=%s",
              ship, landing.getTerritory(), valueWithGuns, home, valueWithGuard));
      if (valueWithGuard <= valueWithGuns) {
        landing.getBombardTerritoryMap().put(ship, bombardFrom);
      } else {
        landing.setBattleResult(null);
      }
    }
  }

  /** What a landing gains, less what the enemy gains by attacking the ships in {@code zones}. */
  private double findLandingValue(final ProTerritory landing, final Set<Territory> zones) {
    final ProBattleResult result =
        calc.calculateBattleResults(
            proData,
            landing.getTerritory(),
            landing.getUnits(),
            landing.getMaxEnemyDefenders(player),
            landing.getBombardTerritoryMap().keySet());
    return result.getTuvSwing()
        + result.getWinPercentage() / 100 * productionWithObjectives(landing.getTerritory())
        - zones.stream().mapToDouble(this::findEnemyGainAtSea).sum();
  }

  /** What the enemy gains by attacking the ships that the planned attacks leave in a zone. */
  private double findEnemyGainAtSea(final Territory zone) {
    final ProTerritory enemyAttack = territoryManager.getEnemyAttackOptions().getMax(zone);
    if (enemyAttack == null) {
      return 0;
    }
    final Set<Unit> defenders =
        new HashSet<>(zone.getMatches(Matches.isUnitAllied(player).and(Matches.unitIsSea())));
    for (final ProTerritory patd : territoryManager.getAttackOptions().getTerritoryMap().values()) {
      if (patd.getUnits().isEmpty()) {
        continue;
      }
      defenders.removeAll(patd.getUnits());
      for (final Map<Unit, Territory> unitZones :
          List.of(patd.getTransportTerritoryMap(), patd.getBombardTerritoryMap())) {
        unitZones.forEach(
            (unit, end) -> {
              if (end.equals(zone)) {
                defenders.add(unit);
              } else {
                defenders.remove(unit);
              }
            });
      }
    }
    return Math.max(
        0,
        calc.calculateBattleResults(proData, zone, enemyAttack.getMaxUnits(), defenders, List.of())
            .getTuvSwing());
  }

  /**
   * Whether enemy air can scramble into {@code unloadZone} and beat the units there. The engine
   * reloads the cargo before that sea battle, so a lost battle sinks the transports with their
   * cargo and the landing in {@code target} never happens.
   */
  private boolean isLostToScramble(
      final Territory target, final Territory unloadZone, final Collection<Unit> unloadingUnits) {
    final ProTerritory zoneAttack =
        territoryManager.getAttackOptions().getTerritoryMap().get(unloadZone);
    if (!unloadZone.isWater()
        || !Properties.getScrambleRulesInEffect(data.getProperties())
        || (zoneAttack != null && !zoneAttack.getUnits().isEmpty())) {
      return false;
    }
    // without "Scramble To Any Amphibious Assault" only the landing's target scrambles to the zone
    final boolean fromAnywhere = Properties.getScrambleToAnyAmphibiousAssault(data.getProperties());
    final List<Unit> scramblers = new ArrayList<>();
    new ScrambleLogic(data, player, Set.of(unloadZone))
        .getUnitsThatCanScrambleByDestination()
        .getOrDefault(unloadZone, Map.of())
        .forEach(
            (from, airbasesAndScramblers) -> {
              if (fromAnywhere || from.equals(target)) {
                scramblers.addAll(
                    ProTerritoryManager.maxScramblers(unloadZone, airbasesAndScramblers));
              }
            });
    if (scramblers.isEmpty()) {
      return false;
    }
    final Set<Unit> attackers = new HashSet<>(unloadingUnits);
    attackers.addAll(unloadZone.getMatches(Matches.unitIsOwnedBy(player)));
    final ProBattleResult result =
        calc.calculateBattleResults(proData, unloadZone, attackers, scramblers, List.of());
    ProLogger.debug(
        unloadZone
            + " scramble check for "
            + target
            + ", scramblers="
            + scramblers.size()
            + ", win%="
            + result.getWinPercentage());
    return result.getWinPercentage() < proData.getWinPercentage();
  }

  /** What a landing is worth in production and objectives; if it can't hold, only until then. */
  private int incomeFromLanding(final ProTerritory patd) {
    final Territory t = patd.getTerritory();
    return patd.isCanHold()
        ? productionWithObjectives(t)
        : TerritoryAttachment.getProduction(t)
            + (int) Math.round(ProNationalObjectiveUtils.valueUntilRetaken(proData, player, t));
  }

  /** The production of {@code t} plus what it is worth in national objectives. */
  private int productionWithObjectives(final Territory t) {
    return TerritoryAttachment.getProduction(t)
        + (int) Math.round(ProNationalObjectiveUtils.value(proData, player, t));
  }

  /**
   * Whether target {@code patd} gets the capital boost in target ranking: taking it stops its
   * owner's income, or liberates the capital of {@code player} or an ally and can be held, since a
   * liberated capital lost again pays its owner's income to the captor.
   */
  static boolean isCapitalWorthTargeting(
      final ProTerritory patd, final GamePlayer player, final GameData data) {
    final Territory t = patd.getTerritory();
    return ProUtils.captureStopsIncome(t, data.getMap())
        || (patd.isCanHold() && ProUtils.liberatedCapitalOwner(t, player, data).isPresent());
  }

  /**
   * Whether taking {@code t} gets the capital boost: it stops its owner's income, or liberates the
   * capital of {@code player} or an ally.
   */
  static boolean isCapitalWorthBoosting(
      final Territory t, final GamePlayer player, final GameData data) {
    return ProUtils.captureStopsIncome(t, data.getMap())
        || ProUtils.liberatedCapitalOwner(t, player, data).isPresent();
  }

  /**
   * Whether {@code t}, held by {@code player} or an ally, gets the capital boost in defence
   * ranking: an enemy taking it would get the {@link #isCapitalWorthBoosting} boost.
   */
  static boolean isCapitalWorthDefending(
      final Territory t, final GamePlayer player, final GameData data) {
    return ProUtils.getEnemyPlayers(player).stream()
        .anyMatch(enemy -> isCapitalWorthBoosting(t, enemy, data));
  }

  private void determineUnitsToAttackWith(
      final List<ProTerritory> prioritizedTerritories, final List<Unit> alreadyMovedUnits) {

    ProLogger.info("Determine units to attack each territory with");

    final Map<Territory, ProTerritory> attackMap =
        territoryManager.getAttackOptions().getTerritoryMap();
    final ProOtherMoveOptions enemyAttackOptions = territoryManager.getEnemyAttackOptions();
    final Map<Unit, Set<Territory>> unitAttackMap =
        territoryManager.getAttackOptions().getUnitMoveMap();

    // Assign units to territories by prioritization
    while (true) {
      Map<Unit, Set<Territory>> sortedUnitAttackOptions =
          tryToAttackTerritories(prioritizedTerritories, alreadyMovedUnits);
      if (proData.isBeta()) {
        reassignSparePlanes(prioritizedTerritories);
      }

      // Clear bombers
      attackMap.values().forEach(proTerritory -> proTerritory.getBombers().clear());

      // Get all units that have already moved
      final Set<Unit> alreadyAttackedWithUnits = new HashSet<>();
      for (final ProTerritory t : attackMap.values()) {
        alreadyAttackedWithUnits.addAll(t.getUnits());
        alreadyAttackedWithUnits.addAll(t.getAmphibAttackMap().keySet());
      }

      // Check to see if any territories can be bombed
      determineTerritoriesThatCanBeBombed(
          attackMap, sortedUnitAttackOptions, alreadyAttackedWithUnits);

      // Re-sort attack options
      sortedUnitAttackOptions =
          ProSortMoveOptionsUtils.sortUnitNeededOptionsThenAttack(
              proData, player, sortedUnitAttackOptions, attackMap, calc);
      final List<Unit> addedUnits = new ArrayList<>();
      final List<Unit> idlePlanes = new ArrayList<>();

      // Set air units in any territory with no AA (don't move planes to empty territories)
      for (final Unit unit : sortedUnitAttackOptions.keySet()) {
        final boolean isAirUnit = unit.getUnitAttachment().isAir();
        if (!isAirUnit) {
          continue; // skip non-air units
        }
        Territory minWinTerritory = null;
        double minWinPercentage = Double.MAX_VALUE;
        final List<ProTerritory> candidates = new ArrayList<>();
        for (final Territory t : sortedUnitAttackOptions.get(unit)) {
          final ProTerritory patd = attackMap.get(t);

          // Check if air unit should avoid this territory due to no guaranteed safe landing
          // location
          final boolean isEnemyFactory =
              ProMatches.territoryHasInfraFactoryAndIsEnemyLand(player).test(t);
          if (!isEnemyFactory && !canAirSafelyLandAfterAttack(unit, t)) {
            continue;
          }
          final ProBattleResult result = getOrEstimateBattleResult(patd);
          if (proData.isBeta() && canAirTipAttack(t, patd)) {
            candidates.add(patd);
          }
          if (result.getWinPercentage() < minWinPercentage
              || (!result.isHasLandUnitRemaining() && minWinTerritory == null)) {
            final List<Unit> attackingUnits = patd.getUnits();
            final List<Unit> defendingUnits = patd.getMaxEnemyDefenders(player);
            final boolean isOverwhelmingWin =
                ProBattleUtils.checkForOverwhelmingWin(t, attackingUnits, defendingUnits);
            final boolean hasAa = defendingUnits.stream().anyMatch(Matches.unitIsAaForAnything());
            if (!hasAa && !isOverwhelmingWin) {
              minWinPercentage = result.getWinPercentage();
              minWinTerritory = t;
            }
          }
        }
        Territory target = airTarget(candidates, minWinTerritory);
        if (proData.isBeta() && target != null && winsForSure(attackMap.get(target))) {
          target =
              mostImprovedAttack(unit, candidates).map(ProTerritory::getTerritory).orElse(null);
          if (target == null) {
            idlePlanes.add(unit);
          }
        }
        if (target != null) {
          attackMap.get(target).setBattleResult(null);
          attackMap.get(target).addUnit(unit);
          addedUnits.add(unit);
        }
      }
      sortedUnitAttackOptions.keySet().removeAll(addedUnits);
      sortedUnitAttackOptions.keySet().removeAll(idlePlanes);

      // Re-sort attack options
      sortedUnitAttackOptions =
          ProSortMoveOptionsUtils.sortUnitNeededOptionsThenAttack(
              proData, player, sortedUnitAttackOptions, attackMap, calc);

      // Find territory that we can try to hold that needs unit
      for (final Unit unit : sortedUnitAttackOptions.keySet()) {
        if (addedUnits.contains(unit)) {
          continue;
        }
        Territory minWinTerritory = null;
        for (final Territory t : sortedUnitAttackOptions.get(unit)) {
          final ProTerritory patd = attackMap.get(t);
          if (patd.isCanHold()) {

            // Check if I already have enough attack units to win in 2 rounds
            final ProBattleResult result = getOrEstimateBattleResult(patd);
            final List<Unit> attackingUnits = patd.getUnits();
            final List<Unit> defendingUnits = patd.getMaxEnemyDefenders(player);
            final boolean isOverwhelmingWin =
                ProBattleUtils.checkForOverwhelmingWin(t, attackingUnits, defendingUnits);
            if (!isOverwhelmingWin && result.getBattleRounds() > 2) {
              minWinTerritory = t;
              break;
            }
          }
        }
        if (minWinTerritory != null) {
          attackMap.get(minWinTerritory).setBattleResult(null);
          final List<Unit> unitsToAdd =
              ProTransportUtils.getUnitsToAdd(proData, unit, alreadyMovedUnits, attackMap);
          attackMap.get(minWinTerritory).addUnits(unitsToAdd);
          addedUnits.addAll(unitsToAdd);
        }
      }
      sortedUnitAttackOptions.keySet().removeAll(addedUnits);

      // Re-sort attack options
      sortedUnitAttackOptions =
          ProSortMoveOptionsUtils.sortUnitNeededOptionsThenAttack(
              proData, player, sortedUnitAttackOptions, attackMap, calc);

      // Add sea units to any territory that significantly increases TUV gain
      for (final Unit unit : sortedUnitAttackOptions.keySet()) {
        final boolean isSeaUnit = unit.getUnitAttachment().isSea();
        if (!isSeaUnit) {
          continue; // skip non-sea units
        }
        for (final Territory t : sortedUnitAttackOptions.get(unit)) {
          final ProTerritory patd = attackMap.get(t);
          final ProBattleResult result = getOrEstimateBattleResult(patd);
          final List<Unit> attackers = new ArrayList<>(patd.getUnits());
          attackers.add(unit);
          final ProBattleResult result2 =
              calc.estimateAttackBattleResults(
                  proData,
                  t,
                  attackers,
                  patd.getMaxEnemyDefenders(player),
                  patd.getBombardTerritoryMap().keySet());
          final double unitValue = proData.getUnitValue(unit.getType());
          if ((result2.getTuvSwing() - unitValue / 3) > result.getTuvSwing()) {
            patd.setBattleResult(null);
            patd.addUnit(unit);
            addedUnits.add(unit);
            break;
          }
        }
      }
      sortedUnitAttackOptions.keySet().removeAll(addedUnits);

      // Determine if all attacks are worth it
      final List<Unit> usedUnits = new ArrayList<>();
      for (final ProTerritory patd : prioritizedTerritories) {
        usedUnits.addAll(patd.getUnits());
      }
      ProTerritory territoryToRemove = null;
      for (final ProTerritory patd : prioritizedTerritories) {
        final Territory t = patd.getTerritory();

        // Find battle result
        final ProBattleResult result = getOrEstimateBattleResult(patd);

        // Determine enemy counter-attack results
        boolean canHold = true;
        double enemyCounterTuvSwing = 0;
        if (enemyAttackOptions.getMax(t) != null
            && !ProMatches.territoryIsWaterAndAdjacentToOwnedFactory(player).test(t)) {
          List<Unit> remainingUnitsToDefendWith =
              CollectionUtils.getMatches(
                  result.getAverageAttackersRemaining(), Matches.unitIsAir().negate());
          ProBattleResult result2 =
              calc.calculateBattleResults(proData, patd, remainingUnitsToDefendWith);
          if (patd.isCanHold() && result2.getTuvSwing() > 0) {
            final List<Unit> unusedUnits = new ArrayList<>(patd.getMaxUnits());
            unusedUnits.addAll(patd.getMaxAmphibUnits());
            unusedUnits.removeAll(usedUnits);
            unusedUnits.addAll(remainingUnitsToDefendWith);
            final ProBattleResult result3 = calc.calculateBattleResults(proData, patd, unusedUnits);
            if (result3.getTuvSwing() < result2.getTuvSwing()) {
              result2 = result3;
              remainingUnitsToDefendWith = unusedUnits;
            }
          }
          canHold = canHoldAgainstCounterAttack(t, result2);
          if (result2.getTuvSwing() > 0) {
            enemyCounterTuvSwing = result2.getTuvSwing();
          }
          ProLogger.trace(
              "Territory="
                  + t.getName()
                  + ", CanHold="
                  + canHold
                  + ", MyDefenders="
                  + remainingUnitsToDefendWith.size()
                  + ", EnemyAttackers="
                  + patd.getMaxEnemyUnits().size()
                  + ", win%="
                  + result2.getWinPercentage()
                  + ", EnemyTUVSwing="
                  + result2.getTuvSwing()
                  + ", hasLandUnitRemaining="
                  + result2.isHasLandUnitRemaining());
        }

        // Find attack value
        final boolean isNeutral = ProUtils.isNeutralLand(t);
        int capturableUnits = 0;
        if (Matches.territoryIsLand().test(t)) {
          capturableUnits =
              t.getUnitCollection()
                  .countMatches(Matches.unitCanBeCapturedOnEnteringThisTerritory(player, t));
        }
        final boolean isFfa = ProUtils.isFfa(data, player);
        final double territoryValue =
            ProScoring.attackedTerritoryValue(
                    !t.isWater(),
                    canHold,
                    !canHold && !patd.getAmphibAttackMap().isEmpty(),
                    ProMatches.territoryHasInfraFactoryAndIsLand().test(t),
                    isFfa,
                    capturableUnits,
                    TerritoryAttachment.getProduction(t))
                + ProUtils.capitalValue(t, data)
                + ProUtils.capturedTreasury(t, data);
        double attackValue =
            ProScoring.attackValue(
                result.getTuvSwing() + findExpectedThreatRelief(t, result),
                isFfa,
                territoryValue,
                result.getWinPercentage(),
                enemyCounterTuvSwing);
        if (proData.isBeta() && t.isWater() && attackValue < 0) {
          // Ships that are lost anyway cost nothing more here
          attackValue +=
              TRADE_COUNTER_WEIGHT
                  * Math.min(
                      enemyCounterTuvSwing, findEnemyGainWithoutAttack(patd, patd.getUnits()));
        }
        boolean allUnitsCanAttackOtherTerritory = true;
        if (isNeutral && attackValue < 0) {
          for (final Unit u : patd.getUnits()) {
            boolean canAttackOtherTerritory = false;
            for (final ProTerritory patd2 : prioritizedTerritories) {
              if (!patd.equals(patd2)
                  && unitAttackMap.get(u) != null
                  && unitAttackMap.get(u).contains(patd2.getTerritory())) {
                canAttackOtherTerritory = true;
                break;
              }
            }
            if (!canAttackOtherTerritory) {
              allUnitsCanAttackOtherTerritory = false;
              break;
            }
          }
        }

        // Determine whether to remove attack
        if (!patd.isStrafing()
            && (capturesTooRarely(result)
                || ProScoring.isNotWorthAttacking(
                    isNeutral,
                    canHold,
                    attackValue,
                    allUnitsCanAttackOtherTerritory,
                    result.getBattleRounds()))) {
          territoryToRemove = patd;
        }
        ProLogger.debug(
            patd.getResultString()
                + ", attackValue="
                + attackValue
                + ", territoryValue="
                + territoryValue
                + ", allUnitsCanAttackOtherTerritory="
                + allUnitsCanAttackOtherTerritory
                + " with attackers="
                + patd.getUnits());
      }

      // Determine whether all attacks are successful or try to hold fewer territories
      if (territoryToRemove == null) {
        break;
      }

      prioritizedTerritories.remove(territoryToRemove);
      ProLogger.debug("Removing " + territoryToRemove.getTerritory().getName());
    }
  }

  /** Whether a captured territory holds against the enemy's max counter-attack result. */
  private boolean canHoldAgainstCounterAttack(
      final Territory t, final ProBattleResult counterAttack) {
    return (!counterAttack.isHasLandUnitRemaining() && !t.isWater())
        || (counterAttack.getTuvSwing() < 0)
        || (counterAttack.getWinPercentage() < proData.getMinWinPercentage());
  }

  /**
   * For each planned land attack I can't hold, compares taking it (its value as a trade, see {@link
   * #tradeValue}) with fighting 1 to {@link #STRAFE_MAX_ROUNDS} rounds and retreating (the TUV
   * swing until the retreat). Returns the attacks to strafe, by territory name, with the rounds to
   * fight, where strafing beats taking by {@link #STRAFE_MARGIN} and gains TUV.
   *
   * <p>Without this, an attack the counter-attack retakes is fought to the end and the survivors
   * are lost to the counter (eg Germany into Karelia next to a large Russian stack).
   */
  private Map<String, Integer> planStrafes() {
    final Map<String, Integer> strafes = new HashMap<>();
    for (final ProTerritory patd : territoryManager.getAttackOptions().getTerritoryMap().values()) {
      final Territory t = patd.getTerritory();
      if (t.isWater()
          || patd.getUnits().isEmpty()
          || patd.isStrafing()
          || !patd.getAmphibAttackMap().isEmpty()
          || !patd.getBombardTerritoryMap().isEmpty()
          || patd.getMaxEnemyUnits().isEmpty()
          || patd.getUnits().stream().noneMatch(Matches.unitIsLand())) {
        continue;
      }
      final List<Unit> defenders = patd.getMaxEnemyDefenders(player);
      if (defenders.stream().noneMatch(Matches.unitIsNotInfrastructure())) {
        continue;
      }
      final TradeTrial take = evaluateTrade(patd, patd.getUnits());
      if (!isTrade(patd, take)) {
        continue;
      }
      final Strafe strafe = bestStrafe(patd, take);
      ProLogger.debug(
          "Strafe check: "
              + t.getName()
              + " take value="
              + take.value()
              + ", best strafe value="
              + strafe.value()
              + " in "
              + strafe.rounds()
              + " rounds");
      if (strafe.beats(take)) {
        strafes.put(t.getName(), strafe.rounds());
      }
    }
    return strafes;
  }

  /**
   * Sends everything in reach at an enemy capital that I and the allies who move before its owner
   * are likely to take together, if my part is worth what I lose. The attack must not retreat: what
   * it kills is what lets them through.
   */
  private void openAlliedAttackOnCapital(final List<ProTerritory> attackOptions) {
    final Map<Territory, ProTerritory> attackMap =
        territoryManager.getAttackOptions().getTerritoryMap();
    final Set<Unit> landing = new HashSet<>();
    attackMap.values().forEach(a -> a.getAmphibAttackMap().values().forEach(landing::addAll));
    for (final Territory capital : ProUtils.getLiveEnemyCapitals(data, player)) {
      final ProTerritory attack = attackMap.get(capital);
      if (attack == null
          || !attack.getUnits().isEmpty()
          || !ProUtils.captureStopsIncome(capital, data.getMap())) {
        continue;
      }
      final List<Unit> mine = new ArrayList<>(attack.getMaxUnits());
      mine.removeAll(landing);
      final List<ProCaptureChainUtils.Army> armies = new ArrayList<>();
      armies.add(new ProCaptureChainUtils.Army(mine, List.of()));
      armies.addAll(findAlliedArmiesBeforeOwnerMoves(capital));
      if (mine.stream().noneMatch(Matches.unitIsLand()) || armies.size() < 2) {
        continue;
      }
      final Collection<Unit> defenders = attack.getMaxEnemyDefenders(player);
      ProLogger.debug("Armies that can attack " + capital.getName() + " in turn: " + armies);
      final double chance =
          ProCaptureChainUtils.simulateCapture(proData, calc, capital, defenders, armies);
      if (chance < MIN_ALLIED_CAPTURE_PERCENTAGE) {
        continue;
      }
      final double chanceWithoutMe =
          ProCaptureChainUtils.simulateCapture(
              proData, calc, capital, defenders, armies.subList(1, armies.size()));
      final double gain =
          (chance - chanceWithoutMe) / 100 * ProCaptureChainUtils.lossValue(proData, capital);
      final double cost =
          -calc.callBattleCalc(proData, capital, mine, defenders, List.of()).getTuvSwing();
      ProLogger.info(
          String.format(
              "Attack on %s with allies: %.0f%% to take it, %.0f%% without me, gains %.0f PUs for %.0f",
              capital.getName(), chance, chanceWithoutMe, gain, cost));
      if (gain <= cost) {
        continue;
      }
      for (final ProTerritory other : attackMap.values()) {
        if (other.getUnits().removeAll(mine)) {
          other.setBattleResult(null);
          if (capturesTooRarely(getOrEstimateBattleResult(other))) {
            other.getUnits().clear();
            other.getAmphibAttackMap().clear();
            other.getBombardTerritoryMap().clear();
            other.setBattleResult(null);
          }
        }
      }
      attack.addUnits(mine);
      attack.setStrafing(true);
      attack.setBattleResult(null);
      attack.estimateBattleResult(calc, player);
      if (!attackOptions.contains(attack)) {
        attackOptions.add(attack);
      }
      return;
    }
  }

  /**
   * What each ally who moves before the owner of {@code capital} can send there by land and air.
   */
  private List<ProCaptureChainUtils.Army> findAlliedArmiesBeforeOwnerMoves(
      final Territory capital) {
    final GamePlayer owner = capital.getOwner();
    final ProData ownerData = new ProData();
    ownerData.initializeSimulation(null, data, owner);
    final ProTerritoryManager ownerManager = new ProTerritoryManager(calc, ownerData);
    ownerManager.populateEnemyAttackOptions(List.of(), List.of(capital));
    final List<ProCaptureChainUtils.Army> armies = new ArrayList<>();
    for (final GamePlayer next : ProUtils.getOtherPlayersInTurnOrder(player)) {
      if (next.equals(owner)) {
        break;
      }
      if (!next.isAllied(player)) {
        continue;
      }
      ownerManager.getEnemyAttackOptions().getAll(capital).stream()
          .map(ProTerritory::getMaxUnits)
          .filter(units -> units.stream().anyMatch(Matches.unitIsOwnedBy(next)))
          .filter(units -> units.stream().anyMatch(Matches.unitIsLand()))
          .forEach(units -> armies.add(new ProCaptureChainUtils.Army(units, List.of())));
    }
    return armies;
  }

  /** The best number of rounds to fight before retreating, and its value. */
  private record Strafe(int rounds, double value) {
    boolean beats(final TradeTrial take) {
      return rounds > 0 && value > Math.max(0, take.value()) + STRAFE_MARGIN;
    }
  }

  /**
   * The best strafe of a trade's attackers: 1 to {@link #STRAFE_MAX_ROUNDS} rounds, valued by the
   * TUV swing until the retreat; a strafe that wins outright first also takes the territory and
   * leaves its units to the counter-attack, as in {@code take}.
   */
  private Strafe bestStrafe(final ProTerritory patd, final TradeTrial take) {
    final Territory t = patd.getTerritory();
    final double takenWorth =
        tradedTerritoryWorth(t, data)
            - (take.counter() == null
                ? 0
                : TRADE_COUNTER_WEIGHT * Math.max(0, take.counter().getTuvSwing()));
    int bestRounds = 0;
    double bestValue = 0;
    for (int rounds = 1; rounds <= STRAFE_MAX_ROUNDS; rounds++) {
      final ProBattleResult strafe =
          calc.callBattleCalcRetreatAfterRound(
              proData, t, take.attackers(), patd.getMaxEnemyDefenders(player), List.of(), rounds);
      final double value = strafe.getTuvSwing() + strafe.getWinPercentage() / 100 * takenWorth;
      if (value > bestValue) {
        bestValue = value;
        bestRounds = rounds;
      }
    }
    return new Strafe(bestRounds, bestValue);
  }

  /** A trial attack, its battle result, the counter-attack on it and its value as a trade. */
  private record TradeTrial(
      List<Unit> attackers,
      ProBattleResult result,
      @Nullable ProBattleResult counter,
      double value) {}

  private TradeTrial evaluateTrade(final ProTerritory patd, final List<Unit> attackers) {
    final ProBattleResult result =
        calc.estimateAttackBattleResults(
            proData,
            patd.getTerritory(),
            attackers,
            patd.getMaxEnemyDefenders(player),
            patd.getBombardTerritoryMap().keySet());
    final List<Unit> leftThere =
        CollectionUtils.getMatches(result.getAverageAttackersRemaining(), Matches.unitIsNotAir());
    final ProBattleResult counter =
        leftThere.isEmpty() ? null : calc.calculateBattleResults(proData, patd, leftThere);
    return new TradeTrial(
        List.copyOf(attackers), result, counter, tradeValue(patd, result, counter));
  }

  /**
   * Whether a trial capture is a trade: the enemy's counter-attack on the land units the attack is
   * expected to leave there (not every unit that could attack) retakes it.
   */
  private boolean isTrade(final ProTerritory patd, final TradeTrial trial) {
    return trial.counter() != null
        && !canHoldAgainstCounterAttack(patd.getTerritory(), trial.counter());
  }

  /**
   * A can't-hold trade's value: the battle's TUV swing plus the territory's worth times win%, minus
   * {@link #TRADE_COUNTER_WEIGHT} times the enemy's counter-attack TUV swing against the land units
   * left there.
   */
  private double tradeValue(
      final ProTerritory patd,
      final ProBattleResult result,
      @Nullable final ProBattleResult counter) {
    final double counterSwing =
        counter == null ? 0 : TRADE_COUNTER_WEIGHT * Math.max(0, counter.getTuvSwing());
    return result.getTuvSwing()
        + tradedTerritoryWorth(patd.getTerritory(), data) * result.getWinPercentage() / 100
        - counterSwing;
  }

  /** What a land capture I can't hold is worth, as in the attack value. */
  static double tradedTerritoryWorth(final Territory t, final GameData data) {
    final int isFactory = ProMatches.territoryHasInfraFactoryAndIsLand().test(t) ? 1 : 0;
    return (2 + isFactory) * TerritoryAttachment.getProduction(t)
        + ProUtils.capitalValue(t, data)
        + ProUtils.capturedTreasury(t, data);
  }

  private void determineTerritoriesThatCanBeBombed(
      final Map<Territory, ProTerritory> attackMap,
      final Map<Unit, Set<Territory>> sortedUnitAttackOptions,
      final Set<Unit> alreadyAttackedWithUnits) {
    final boolean raidsMayBePrecededByAirBattles =
        Properties.getRaidsMayBePreceededByAirBattles(data.getProperties());
    for (final Map.Entry<Unit, Set<Territory>> bomberEntry :
        territoryManager.getAttackOptions().getBomberMoveMap().entrySet()) {
      final Unit bomber = bomberEntry.getKey();
      if (alreadyAttackedWithUnits.contains(bomber) && !proData.isBeta()) {
        continue; // already attacked bombers cannot move
      }
      Collection<Territory> bomberTargetTerritories = bomberEntry.getValue();
      if (raidsMayBePrecededByAirBattles) {
        // Avoid territories with the potential of air battles
        bomberTargetTerritories =
            CollectionUtils.getMatches(
                bomberTargetTerritories,
                terr ->
                    !AirBattle.territoryCouldPossiblyHaveAirBattleDefenders(
                        terr, player, data, true));
      }
      if (alreadyAttackedWithUnits.contains(bomber)) {
        moveBomberFromSurplusAttackToFreeRaid(attackMap, bomberTargetTerritories, bomber);
        continue;
      }
      determineBestBombingAttackForBomber(
          attackMap, sortedUnitAttackOptions, bomberTargetTerritories, bomber);
    }
  }

  /**
   * Takes a warship out of a sea attack that still wins without it when it is the only way to block
   * every enemy transport route to land the enemy can take only by landing, so that non-combat move
   * can park it in the blocking zone.
   */
  private void releaseSeaBlockersFromAttacks() {
    final Map<Territory, ProTerritory> attackMap =
        territoryManager.getAttackOptions().getTerritoryMap();
    final Map<Unit, Territory> enemyTransports =
        ProSeaBlockerUtils.findEnemyTransportsWithCargo(data, player);
    if (enemyTransports.isEmpty()) {
      return;
    }
    final Set<Unit> attacking = findAttackingUnits(attackMap.values());
    final List<Territory> candidates =
        CollectionUtils.getMatches(
            data.getMap().getTerritories(),
            Matches.isTerritoryAllied(player).and(Matches.territoryIsLand()));
    final Map<Territory, Double> targets =
        ProSeaBlockerUtils.findAmphibOnlyTargets(
            proData,
            calc,
            territoryManager.getEnemyAttackOptions(),
            candidates,
            t ->
                CollectionUtils.getMatches(
                    t.getUnits(), Matches.isUnitAllied(player).and(u -> !attacking.contains(u))));
    final Predicate<Unit> warship =
        Matches.unitIsOwnedBy(player)
            .and(Matches.unitIsSea())
            .and(Matches.unitIsSeaTransport().negate())
            .and(Matches.unitIsCarrier().negate());
    final Set<Territory> blocks = new HashSet<>();
    for (final Territory target : targets.keySet()) {
      if (!ProSeaBlockerUtils.canUnloadAt(data, enemyTransports, target, blocks)) {
        continue;
      }
      // Differs per target: releasing a ship can leave an attack without units
      final Set<Territory> attacked = attackedTerritories();
      // A warship that isn't attacking can already block: non-combat move will use it
      boolean freeBlocker = false;
      Unit bestShip = null;
      Territory bestZone = null;
      ProTerritory bestFrom = null;
      for (final Territory z : data.getMap().getTerritories()) {
        if (!z.isWater()) {
          continue;
        }
        for (final Unit u : z.getMatches(warship)) {
          final Optional<Territory> blockZone =
              findBlockZone(enemyTransports, target, blocks, attacked, z, u);
          if (blockZone.isEmpty()) {
            continue;
          }
          if (!attacking.contains(u)) {
            freeBlocker = true;
            break;
          }
          final ProTerritory from =
              attackMap.values().stream()
                  .filter(patd -> patd.getUnits().contains(u))
                  .findAny()
                  .orElse(null);
          if (from == null
              || (bestShip != null
                  && proData.getUnitValue(u.getType())
                      >= proData.getUnitValue(bestShip.getType()))) {
            continue;
          }
          final List<Unit> without = new ArrayList<>(from.getUnits());
          without.remove(u);
          final List<Unit> defenders = from.getMaxEnemyDefenders(player);
          final ProBattleResult with =
              calc.estimateAttackBattleResults(
                  proData,
                  from.getTerritory(),
                  from.getUnits(),
                  defenders,
                  from.getBombardTerritoryMap().keySet());
          final ProBattleResult withoutResult =
              calc.estimateAttackBattleResults(
                  proData,
                  from.getTerritory(),
                  without,
                  defenders,
                  from.getBombardTerritoryMap().keySet());
          if (withoutResult.getWinPercentage() >= proData.getWinPercentage()
              || withoutResult.getWinPercentage() >= with.getWinPercentage() - 1) {
            bestShip = u;
            bestZone = blockZone.get();
            bestFrom = from;
          }
        }
        if (freeBlocker) {
          break;
        }
      }
      if (freeBlocker || bestShip == null) {
        continue;
      }
      bestFrom.getUnits().remove(bestShip);
      bestFrom.setBattleResult(null);
      attacking.remove(bestShip);
      blocks.add(bestZone);
      ProLogger.debug(
          "Sea blocker: "
              + bestShip
              + " leaves the attack on "
              + bestFrom.getTerritory()
              + " to block "
              + bestZone
              + " for "
              + target);
    }
  }

  /** The units {@code attacks} use, including ships that only bombard. */
  @VisibleForTesting
  static Set<Unit> findAttackingUnits(final Collection<ProTerritory> attacks) {
    final Set<Unit> attacking = new HashSet<>();
    for (final ProTerritory patd : attacks) {
      attacking.addAll(patd.getUnits());
      attacking.addAll(patd.getAmphibAttackMap().keySet());
      patd.getAmphibAttackMap().values().forEach(attacking::addAll);
      attacking.addAll(patd.getBombers());
      attacking.addAll(patd.getBombardTerritoryMap().keySet());
    }
    return attacking;
  }

  private Set<Territory> attackedTerritories() {
    final Set<Territory> attacked = new HashSet<>();
    for (final ProTerritory patd : territoryManager.getAttackOptions().getTerritoryMap().values()) {
      if (!patd.getUnits().isEmpty() || !patd.getAmphibAttackMap().isEmpty()) {
        attacked.add(patd.getTerritory());
      }
    }
    return attacked;
  }

  private Optional<Territory> findBlockZone(
      final Map<Unit, Territory> enemyTransports,
      final Territory target,
      final Set<Territory> blocks,
      final Set<Territory> attacked,
      final Territory from,
      final Unit ship) {
    for (final Territory z :
        ProSeaBlockerUtils.seaZonesInReach(data, player, from, ship.getMovementLeft().intValue())) {
      if (enemyTransports.containsValue(z)
          || z.anyUnitsMatch(Matches.enemyUnit(player))
          || ProSeaBlockerUtils.enemyCanAttack(player, z, attacked)) {
        continue;
      }
      final Set<Territory> withZone = new HashSet<>(blocks);
      withZone.add(z);
      if (!ProSeaBlockerUtils.canUnloadAt(data, enemyTransports, target, withZone)) {
        return Optional.of(z);
      }
    }
    return Optional.empty();
  }

  /**
   * Moves {@code bomber} out of the attack it was assigned to and onto an enemy factory without AA
   * when the attack still wins without it and loses less TUV swing than the raid's expected damage.
   * Attacks are assigned before raids, so otherwise a bomber that adds little to a won attack never
   * raids.
   */
  private void moveBomberFromSurplusAttackToFreeRaid(
      final Map<Territory, ProTerritory> attackMap,
      final Collection<Territory> bomberTargetTerritories,
      final Unit bomber) {
    final ProTerritory from =
        attackMap.values().stream()
            .filter(patd -> patd.getUnits().contains(bomber))
            .findAny()
            .orElse(null);
    if (from == null) {
      return;
    }
    final Predicate<Unit> bombingTargetMatch =
        Matches.unitCanProduceUnitsAndCanBeDamaged()
            .and(Matches.unitIsLegalBombingTargetBy(bomber));
    Territory raidTerritory = null;
    int maxDamage = 1;
    for (final Territory t : bomberTargetTerritories) {
      if (raidTargetState(t.getMatches(bombingTargetMatch), t) != RaidTargetState.PRODUCING
          || t.anyUnitsMatch(Matches.unitIsAaForBombingThisUnitOnly())
          || !isWorthRaiding(bomber, t)) {
        continue;
      }
      // a raid does at most the territory's production; assume as much per bomber already on it
      final int damage =
          Math.min(
              RAID_DAMAGE,
              TerritoryAttachment.getProduction(t)
                  - RAID_DAMAGE * attackMap.get(t).getBombers().size());
      if (damage > maxDamage) {
        maxDamage = damage;
        raidTerritory = t;
      }
    }
    if (raidTerritory == null) {
      return;
    }
    final List<Unit> withoutBomber = new ArrayList<>(from.getUnits());
    withoutBomber.remove(bomber);
    final Territory t = from.getTerritory();
    final List<Unit> defenders = from.getMaxEnemyDefenders(player);
    final ProBattleResult with =
        calc.estimateAttackBattleResults(
            proData, t, from.getUnits(), defenders, from.getBombardTerritoryMap().keySet());
    final ProBattleResult without =
        calc.estimateAttackBattleResults(
            proData, t, withoutBomber, defenders, from.getBombardTerritoryMap().keySet());
    if (!canSpareBomberForRaid(with, without, proData.getWinPercentage(), maxDamage)) {
      ProLogger.trace(
          "Keep bomber in attack on "
              + t
              + ", win% "
              + with.getWinPercentage()
              + " -> "
              + without.getWinPercentage()
              + ", swing "
              + with.getTuvSwing()
              + " -> "
              + without.getTuvSwing());
      return;
    }
    from.getUnits().remove(bomber);
    from.setBattleResult(null);
    attackMap.get(raidTerritory).getBombers().add(bomber);
    ProLogger.debug(
        "Move bomber ("
            + bomber
            + ") from attack on "
            + t
            + " to raid "
            + raidTerritory
            + ", win% "
            + with.getWinPercentage()
            + " -> "
            + without.getWinPercentage());
  }

  private boolean isWorthRaiding(final Unit bomber, final Territory t) {
    return canAirSafelyLandAfterAttack(bomber, t)
        && (planeLandings == null
            || planeLandings.findLoss(
                    List.of(bomber),
                    t,
                    findAttackingUnits(
                        territoryManager.getAttackOptions().getTerritoryMap().values()))
                <= RAID_DAMAGE);
  }

  /**
   * Whether an attack can give up a bomber for a raid: without it the attack still wins (reaches
   * {@code minWinPercentage} or loses at most 1 point of win chance), still keeps a land unit alive
   * to capture, and loses less TUV swing than the raid's {@code raidDamage}.
   */
  static boolean canSpareBomberForRaid(
      final ProBattleResult with,
      final ProBattleResult without,
      final double minWinPercentage,
      final int raidDamage) {
    final boolean stillWins =
        without.getWinPercentage() >= minWinPercentage
            || without.getWinPercentage() >= with.getWinPercentage() - 1;
    return stillWins
        && (!with.isHasLandUnitRemaining() || without.isHasLandUnitRemaining())
        && without.getTuvSwing() >= with.getTuvSwing() - raidDamage;
  }

  enum RaidTargetState {
    NO_TARGET,
    MAX_DAMAGE,
    IDLE_FACTORY,
    PRODUCING
  }

  static RaidTargetState raidTargetState(final Collection<Unit> targets, final Territory t) {
    if (targets.isEmpty()) {
      return RaidTargetState.NO_TARGET;
    }
    if (targets.stream().allMatch(u -> u.getHowMuchMoreDamageCanThisUnitTake(t) <= 0)) {
      return RaidTargetState.MAX_DAMAGE;
    }
    return targets.stream().anyMatch(u -> UnitUtils.getHowMuchCanUnitProduce(u, t, true, true) > 0)
        ? RaidTargetState.PRODUCING
        : RaidTargetState.IDLE_FACTORY;
  }

  /**
   * Determines the best bombing attack territory for a single {@code bomber}.
   *
   * @param attackMap Attack map
   * @param sortedUnitAttackOptions Sorted attack options
   * @param bomberTargetTerritories Target territories
   * @param bomber Bomber unit
   */
  private void determineBestBombingAttackForBomber(
      final Map<Territory, ProTerritory> attackMap,
      final Map<Unit, Set<Territory>> sortedUnitAttackOptions,
      final Collection<Territory> bomberTargetTerritories,
      final Unit bomber) {
    final Predicate<Unit> bombingTargetMatch =
        Matches.unitCanProduceUnitsAndCanBeDamaged()
            .and(Matches.unitIsLegalBombingTargetBy(bomber));
    Optional<Territory> maxBombingTerritory = Optional.empty();
    int maxBombingScore = MIN_BOMBING_SCORE;
    Optional<Territory> maxIdleFactoryTerritory = Optional.empty();
    int maxIdleFactoryScore = MIN_BOMBING_SCORE;
    for (final Territory t : bomberTargetTerritories) {
      final List<Unit> targetUnits = t.getMatches(bombingTargetMatch);
      final RaidTargetState targetState = raidTargetState(targetUnits, t);
      if ((targetState == RaidTargetState.PRODUCING || targetState == RaidTargetState.IDLE_FACTORY)
          && isWorthRaiding(bomber, t)) {
        final int noAaBombingDefense =
            t.anyUnitsMatch(Matches.unitIsAaForBombingThisUnitOnly()) ? 0 : 1;
        int maxDamageProduction = TerritoryAttachment.getProduction(t);
        // determine damage need for unit (if property allows) and number of same target bombers
        int neededDamageUnits = 0;
        int sameTargetBombersCount = 0;
        final List<Unit> existingAttackingBombers = attackMap.get(t).getBombers();
        if (Properties.getDamageFromBombingDoneToUnitsInsteadOfTerritories(data.getProperties())) {
          final Set<Unit> sameTargetBombers = new HashSet<>();
          for (final Unit target : targetUnits) {
            neededDamageUnits += target.getHowMuchMoreDamageCanThisUnitTake(t);
            final Predicate<Unit> canBombTarget =
                u -> Matches.unitIsLegalBombingTargetBy(u).test(target);
            sameTargetBombers.addAll(
                CollectionUtils.getMatches(existingAttackingBombers, canBombTarget));
          }
          sameTargetBombersCount = sameTargetBombers.size();
        } else {
          sameTargetBombersCount = existingAttackingBombers.size();
        }
        // assume each other bomber causes a damage of 3
        final int remainingDamagePotential =
            maxDamageProduction + neededDamageUnits - 3 * sameTargetBombersCount;
        final int bombingScore = (1 + 9 * noAaBombingDefense) * remainingDamagePotential;
        if (targetState == RaidTargetState.IDLE_FACTORY) {
          if (bombingScore >= maxIdleFactoryScore) {
            maxIdleFactoryScore = bombingScore;
            maxIdleFactoryTerritory = Optional.of(t);
          }
        } else if (bombingScore >= maxBombingScore) {
          maxBombingScore = bombingScore;
          maxBombingTerritory = Optional.of(t);
        }
      }
    }
    // more damage to a factory that already produces nothing only raises its repair bill, so
    // spend the bomber on that only when it has no attack to join
    if (maxBombingTerritory.isEmpty()
        && sortedUnitAttackOptions.getOrDefault(bomber, Set.of()).isEmpty()) {
      maxBombingTerritory = maxIdleFactoryTerritory;
    }
    if (maxBombingTerritory.isPresent()) {
      final Territory t = maxBombingTerritory.get();
      attackMap.get(t).getBombers().add(bomber);
      sortedUnitAttackOptions.remove(bomber);
      ProLogger.debug("Add bomber (" + bomber + ") to " + t);
    }
  }

  private Map<Unit, Set<Territory>> tryToAttackTerritories(
      final List<ProTerritory> prioritizedTerritories, final List<Unit> alreadyMovedUnits) {

    final Map<Territory, ProTerritory> attackMap =
        territoryManager.getAttackOptions().getTerritoryMap();
    final ProOtherMoveOptions enemyAttackOptions = territoryManager.getEnemyAttackOptions();
    final Map<Unit, Set<Territory>> unitAttackMap =
        territoryManager.getAttackOptions().getUnitMoveMap();
    final Map<Unit, Set<Territory>> transportAttackMap =
        territoryManager.getAttackOptions().getTransportMoveMap();
    final Map<Unit, Set<Territory>> bombardMap =
        territoryManager.getAttackOptions().getBombardMap();
    final List<ProTransport> transportMapList =
        territoryManager.getAttackOptions().getTransportList();

    // Reset lists
    for (final ProTerritory t : attackMap.values()) {
      t.getUnits().clear();
      t.getBombardTerritoryMap().clear();
      t.getAmphibAttackMap().clear();
      t.getTransportTerritoryMap().clear();
      t.setBattleResult(null);
    }

    // Sort units by number of attack options and cost
    Map<Unit, Set<Territory>> sortedUnitAttackOptions =
        ProSortMoveOptionsUtils.sortUnitMoveOptions(
            proData, findAttackOptions(unitAttackMap, prioritizedTerritories));
    final List<Unit> addedUnits = new ArrayList<>();

    // Try to set at least one destroyer in each sea territory with subs
    for (final Unit unit : sortedUnitAttackOptions.keySet()) {
      final boolean isDestroyerUnit = unit.getUnitAttachment().isDestroyer();
      if (!isDestroyerUnit) {
        continue; // skip non-destroyer units
      }
      for (final Territory t : sortedUnitAttackOptions.get(unit)) {

        // Add destroyer if territory has subs and a destroyer has been already added
        final ProTerritory patd = attackMap.get(t);
        final List<Unit> defendingUnits = patd.getMaxEnemyDefenders(player);
        if (defendingUnits.stream().anyMatch(Matches.unitHasSubBattleAbilities())
            && patd.getUnits().stream().noneMatch(Matches.unitIsDestroyer())) {
          patd.addUnit(unit);
          addedUnits.add(unit);
          break;
        }
      }
    }
    sortedUnitAttackOptions.keySet().removeAll(addedUnits);

    // Set enough land and sea units in territories to have at least a chance of winning
    for (final Unit unit : sortedUnitAttackOptions.keySet()) {
      final boolean isAirUnit = unit.getUnitAttachment().isAir();
      final boolean isExpensiveLandUnit =
          Matches.unitIsLand().test(unit)
              && proData.getUnitValue(unit.getType()) > 2 * proData.getMinCostPerHitPoint();
      if (isAirUnit || isExpensiveLandUnit || addedUnits.contains(unit)) {
        continue; // skip air and expensive units
      }
      final TreeMap<Double, Territory> estimatesMap = new TreeMap<>();
      for (final Territory t : sortedUnitAttackOptions.get(unit)) {
        final ProTerritory proTerritory = attackMap.get(t);
        if (t.isWater() && !proTerritory.isCanHold()) {
          continue; // ignore sea territories that can't be held
        }
        if (proData.isBeta()
            && !proTerritory.isCanHold()
            && isCheaperLandUnitIdle(unit, t, sortedUnitAttackOptions, addedUnits)) {
          continue; // land units left there are lost, so the cheapest go first
        }
        final List<Unit> defendingUnits = proTerritory.getMaxEnemyDefenders(player);
        double estimate =
            ProBattleUtils.estimateStrengthDifference(t, proTerritory.getUnits(), defendingUnits);
        final boolean hasAa = defendingUnits.stream().anyMatch(Matches.unitIsAaForAnything());
        if (hasAa) {
          estimate -= 10;
        }
        estimatesMap.put(estimate, t);
      }
      if (!estimatesMap.isEmpty() && estimatesMap.firstKey() < 40) {
        final Territory minWinTerritory =
            CollectionUtils.getAny(estimatesMap.entrySet()).getValue();
        final List<Unit> unitsToAdd =
            ProTransportUtils.getUnitsToAdd(proData, unit, alreadyMovedUnits, attackMap);
        attackMap.get(minWinTerritory).addUnits(unitsToAdd);
        addedUnits.addAll(unitsToAdd);
      }
    }
    sortedUnitAttackOptions.keySet().removeAll(addedUnits);

    // Re-sort attack options
    sortedUnitAttackOptions =
        ProSortMoveOptionsUtils.sortUnitNeededOptionsThenAttack(
            proData, player, sortedUnitAttackOptions, attackMap, calc);

    // Set non-air units in territories that can be held
    for (final Unit unit : sortedUnitAttackOptions.keySet()) {
      final boolean isAirUnit = unit.getUnitAttachment().isAir();
      if (isAirUnit || addedUnits.contains(unit)) {
        continue; // skip air units
      }
      Territory minWinTerritory = null;
      double minWinPercentage = proData.getWinPercentage();
      for (final Territory t : sortedUnitAttackOptions.get(unit)) {
        final ProTerritory patd = attackMap.get(t);
        if (!patd.isCurrentlyWins() && patd.isCanHold()) {
          final ProBattleResult result = getOrEstimateBattleResult(patd);
          if (result.getWinPercentage() < minWinPercentage
              || (!result.isHasLandUnitRemaining() && minWinTerritory == null)) {
            minWinPercentage = result.getWinPercentage();
            minWinTerritory = t;
          }
        }
      }
      if (minWinTerritory != null) {
        attackMap.get(minWinTerritory).setBattleResult(null);
        final List<Unit> unitsToAdd =
            ProTransportUtils.getUnitsToAdd(proData, unit, alreadyMovedUnits, attackMap);
        attackMap.get(minWinTerritory).addUnits(unitsToAdd);
        addedUnits.addAll(unitsToAdd);
      }
    }
    addedUnits.forEach(sortedUnitAttackOptions.keySet()::remove);

    // Re-sort attack options
    sortedUnitAttackOptions =
        ProSortMoveOptionsUtils.sortUnitNeededOptionsThenAttack(
            proData, player, sortedUnitAttackOptions, attackMap, calc);

    // Set air units in territories that can't be held (don't move planes to empty territories)
    for (final Unit unit : sortedUnitAttackOptions.keySet()) {
      final boolean isAirUnit = unit.getUnitAttachment().isAir();
      if (!isAirUnit) {
        continue; // skip non-air units
      }
      Territory minWinTerritory = null;
      double minWinPercentage = proData.getWinPercentage();
      final List<ProTerritory> unsure = new ArrayList<>();
      for (final Territory t : sortedUnitAttackOptions.get(unit)) {
        final ProTerritory patd = attackMap.get(t);
        if (planesMayFillHeldLandFirst && patd.isCanHold()) {
          if (!patd.isCurrentlyWins()
              && canAirTipAttack(t, patd)
              && (canAirSafelyLandAfterAttack(unit, t)
                  || patd.getValue() >= proData.getUnitValue(unit.getType()))) {
            getOrEstimateBattleResult(patd);
            unsure.add(patd);
          }
        } else if (!patd.isCurrentlyWins() && !patd.isCanHold()) {

          // Check if air unit should avoid this territory due to no guaranteed safe landing
          // location
          final boolean isEnemyCapital = ProUtils.getLiveEnemyCapitals(data, player).contains(t);
          final boolean isAdjacentToAlliedCapital =
              Matches.territoryHasNeighborMatching(
                      data.getMap(), ProUtils.getLiveAlliedCapitals(data, player)::contains)
                  .test(t);
          final int range = unit.getMovementLeft().intValue();
          final int distance =
              data.getMap()
                  .getDistanceIgnoreEndForCondition(
                      proData.getUnitTerritory(unit),
                      t,
                      ProMatches.territoryCanMoveAirUnitsAndNoAa(data, player, true));
          final boolean usesMoreThanHalfOfRange = distance > range / 2;
          if (!isEnemyCapital && !isAdjacentToAlliedCapital && usesMoreThanHalfOfRange) {
            continue;
          }

          // Check battle results
          final ProBattleResult result = getOrEstimateBattleResult(patd);
          if (proData.isBeta() && canAirTipAttack(t, patd)) {
            unsure.add(patd);
          }
          if (result.getWinPercentage() < minWinPercentage
              || (!result.isHasLandUnitRemaining() && minWinTerritory == null)) {
            final List<Unit> defendingUnits = patd.getMaxEnemyDefenders(player);
            final boolean hasNoDefenders =
                defendingUnits.stream().noneMatch(ProMatches.unitIsEnemyAndNotInfa(player));
            final boolean isOverwhelmingWin =
                ProBattleUtils.checkForOverwhelmingWin(t, patd.getUnits(), defendingUnits);
            final boolean hasAa = defendingUnits.stream().anyMatch(Matches.unitIsAaForAnything());
            if (!hasNoDefenders
                && !isOverwhelmingWin
                && (!hasAa || result.getWinPercentage() < minWinPercentage)) {
              minWinPercentage = result.getWinPercentage();
              minWinTerritory = t;
              if (patd.isStrafing()) {
                break;
              }
            }
          }
        }
      }
      final Territory target = airTarget(unsure, minWinTerritory);
      if (target != null) {
        attackMap.get(target).setBattleResult(null);
        attackMap.get(target).addUnit(unit);
        addedUnits.add(unit);
      }
    }
    sortedUnitAttackOptions.keySet().removeAll(addedUnits);

    // Re-sort attack options
    sortedUnitAttackOptions =
        ProSortMoveOptionsUtils.sortUnitNeededOptionsThenAttack(
            proData, player, sortedUnitAttackOptions, attackMap, calc);

    // Set remaining units in any territory that needs it (don't move planes to empty territories)
    for (final Unit unit : sortedUnitAttackOptions.keySet()) {
      if (addedUnits.contains(unit)) {
        continue;
      }
      final boolean isAirUnit = unit.getUnitAttachment().isAir();
      Territory minWinTerritory = null;
      double minWinPercentage = proData.getWinPercentage();
      for (final Territory t : sortedUnitAttackOptions.get(unit)) {
        final ProTerritory patd = attackMap.get(t);
        if (!patd.isCurrentlyWins()) {

          // Check if air unit should avoid this territory due to no guaranteed safe landing
          // location
          final boolean territoryValueIsLessThanUnitValue =
              patd.getValue() < proData.getUnitValue(unit.getType());
          if (isAirUnit
              && !canAirSafelyLandAfterAttack(unit, t)
              && (territoryValueIsLessThanUnitValue || (!t.isWater() && !patd.isCanHold()))) {
            continue;
          }
          final ProBattleResult result = getOrEstimateBattleResult(patd);
          if (result.getWinPercentage() < minWinPercentage
              || (!result.isHasLandUnitRemaining() && minWinTerritory == null)) {
            final List<Unit> defendingUnits = patd.getMaxEnemyDefenders(player);
            final boolean hasNoDefenders =
                defendingUnits.stream().noneMatch(ProMatches.unitIsEnemyAndNotInfa(player));
            final boolean isOverwhelmingWin =
                ProBattleUtils.checkForOverwhelmingWin(t, patd.getUnits(), defendingUnits);
            final boolean hasAa = defendingUnits.stream().anyMatch(Matches.unitIsAaForAnything());
            if (!isAirUnit
                || (!hasNoDefenders
                    && !isOverwhelmingWin
                    && (!hasAa || result.getWinPercentage() < minWinPercentage))) {
              minWinPercentage = result.getWinPercentage();
              minWinTerritory = t;
            }
          }
        }
      }
      if (minWinTerritory != null) {
        attackMap.get(minWinTerritory).setBattleResult(null);
        final List<Unit> unitsToAdd =
            ProTransportUtils.getUnitsToAdd(proData, unit, alreadyMovedUnits, attackMap);
        attackMap.get(minWinTerritory).addUnits(unitsToAdd);
        addedUnits.addAll(unitsToAdd);
      }
    }
    sortedUnitAttackOptions.keySet().removeAll(addedUnits);

    // Re-sort attack options
    sortedUnitAttackOptions =
        ProSortMoveOptionsUtils.sortUnitNeededOptions(
            proData, player, sortedUnitAttackOptions, attackMap, calc);

    // If transports can take casualties try placing in naval battles first
    final List<Unit> alreadyAttackedWithTransports = new ArrayList<>();
    if (!Properties.getTransportCasualtiesRestricted(data.getProperties())) {

      // Loop through transports with attack options and determine if any naval battle needs it
      for (final Map.Entry<Unit, Set<Territory>> transportAttackOptionsEntry :
          findAttackOptions(transportAttackMap, prioritizedTerritories).entrySet()) {
        final Unit transport = transportAttackOptionsEntry.getKey();
        // Find current naval battle that needs transport if it isn't transporting units
        for (final Territory t : transportAttackOptionsEntry.getValue()) {
          final ProTerritory patd = attackMap.get(t);
          final List<Unit> defendingUnits = patd.getMaxEnemyDefenders(player);
          if (!patd.isCurrentlyWins()
              && !transport.isTransporting(proData.getUnitTerritory(transport))
              && !defendingUnits.isEmpty()) {
            final ProBattleResult result = getOrEstimateBattleResult(patd);
            if (result.getWinPercentage() < proData.getWinPercentage()
                || !result.isHasLandUnitRemaining()) {
              patd.addUnit(transport);
              patd.setBattleResult(null);
              alreadyAttackedWithTransports.add(transport);
              ProLogger.trace("Adding attack transport to: " + t.getName());
              break;
            }
          }
        }
      }
    }

    // Loop through all my transports and see which can make amphib attack
    final Map<Unit, Set<Territory>> amphibAttackOptions = new HashMap<>();
    for (final ProTransport proTransportData : transportMapList) {

      // If already used to attack then ignore
      if (alreadyAttackedWithTransports.contains(proTransportData.getTransport())) {
        continue;
      }

      // Find number of attack options
      final Set<Territory> canAmphibAttackTerritories = new HashSet<>();
      for (final ProTerritory attackTerritoryData : prioritizedTerritories) {
        if (proTransportData.getTransportMap().containsKey(attackTerritoryData.getTerritory())
            && hasUsableUnloadZone(proTransportData, attackTerritoryData, prioritizedTerritories)) {
          canAmphibAttackTerritories.add(attackTerritoryData.getTerritory());
        }
      }
      if (!canAmphibAttackTerritories.isEmpty()) {
        amphibAttackOptions.put(proTransportData.getTransport(), canAmphibAttackTerritories);
      }
    }

    // Loop through transports with amphib attack options and determine if any land battle needs it
    for (final Map.Entry<Unit, Set<Territory>> amphibAttackOptionsEntry :
        amphibAttackOptions.entrySet()) {
      final Unit transport = amphibAttackOptionsEntry.getKey();
      // Find current land battle results for territories that unit can amphib attack
      Territory minWinTerritory = null;
      double minWinPercentage = proData.getWinPercentage();
      List<Unit> minAmphibUnitsToAdd = null;
      Territory minUnloadFromTerritory = null;
      for (final Territory t : amphibAttackOptionsEntry.getValue()) {
        final ProTerritory patd = attackMap.get(t);
        if (!patd.isCurrentlyWins()) {
          final ProBattleResult result = getOrEstimateBattleResult(patd);
          if (result.getWinPercentage() < minWinPercentage
              || (!result.isHasLandUnitRemaining() && minWinTerritory == null)) {

            // Find units that haven't attacked and can be transported
            final Set<Unit> alreadyAttackedWithUnits =
                ProTransportUtils.getMovedUnits(alreadyMovedUnits, attackMap);
            for (final ProTransport proTransportData : transportMapList) {
              if (proTransportData.getTransport().equals(transport)) {

                // Find units to load
                final Set<Territory> territoriesCanLoadFrom =
                    proTransportData.getTransportMap().get(t);
                final List<Unit> amphibUnitsToAdd =
                    proData.isBeta() && isLostEmptyLand(patd)
                        ? ProTransportUtils.getCheapestUnitToCapture(
                            proData,
                            player,
                            transport,
                            territoriesCanLoadFrom,
                            alreadyAttackedWithUnits)
                        : ProTransportUtils.getUnitsToTransportFromTerritories(
                            player, transport, territoriesCanLoadFrom, alreadyAttackedWithUnits);
                if (amphibUnitsToAdd.isEmpty()) {
                  continue;
                }

                // Find the best territory to move transport
                double minStrengthDifference = Double.POSITIVE_INFINITY;
                minUnloadFromTerritory = null;
                final Set<Territory> territoriesToMoveTransport =
                    data.getMap()
                        .getNeighbors(t, ProMatches.territoryCanMoveSeaUnits(player, false));
                final Set<Territory> loadFromTerritories = new HashSet<>();
                for (final Unit u : amphibUnitsToAdd) {
                  loadFromTerritories.add(proData.getUnitTerritory(u));
                }
                Territory blockedUnloadZone = null;
                for (final Territory destination : territoriesToMoveTransport) {
                  if (proTransportData.getSeaTransportMap().containsKey(destination)
                      && proTransportData
                          .getSeaTransportMap()
                          .get(destination)
                          .containsAll(loadFromTerritories)) {
                    if (proTransportData.getBlockedSeaTerritories().contains(destination)) {
                      // only behind a planned, winning sea battle, and only when no enemy-free
                      // zone serves
                      if (blockedUnloadZone == null
                          && isWinningSeaBattle(destination, prioritizedTerritories)
                          && isValuableLanding(patd, proData.isBeta())) {
                        blockedUnloadZone = destination;
                      }
                      continue;
                    }
                    Set<Unit> attackers = Set.of();
                    if (enemyAttackOptions.getMax(destination) != null) {
                      attackers = enemyAttackOptions.getMax(destination).getMaxUnits();
                    }
                    final List<Unit> defenders =
                        destination.getMatches(Matches.isUnitAllied(player));
                    defenders.add(transport);
                    final double strengthDifference =
                        ProBattleUtils.estimateStrengthDifference(
                            destination, attackers, defenders);
                    if (strengthDifference <= minStrengthDifference) {
                      minStrengthDifference = strengthDifference;
                      minUnloadFromTerritory = destination;
                    }
                  }
                }
                if (minUnloadFromTerritory == null) {
                  minUnloadFromTerritory = blockedUnloadZone;
                }
                minWinTerritory = t;
                minWinPercentage = result.getWinPercentage();
                minAmphibUnitsToAdd = amphibUnitsToAdd;
                break;
              }
            }
          }
        }
      }
      if (minWinTerritory != null) {
        if (minUnloadFromTerritory != null) {
          attackMap
              .get(minWinTerritory)
              .getTransportTerritoryMap()
              .put(transport, minUnloadFromTerritory);
        }
        attackMap.get(minWinTerritory).addUnits(minAmphibUnitsToAdd);
        attackMap.get(minWinTerritory).putAmphibAttackMap(transport, minAmphibUnitsToAdd);
        attackMap.get(minWinTerritory).setBattleResult(null);
        for (final Unit unit : minAmphibUnitsToAdd) {
          sortedUnitAttackOptions.remove(unit);
        }
        ProLogger.trace(
            "Adding amphibious attack to "
                + minWinTerritory
                + ", units="
                + minAmphibUnitsToAdd.size()
                + ", unloadFrom="
                + minUnloadFromTerritory);
      }
    }

    // Get all units that have already moved
    final Set<Unit> alreadyAttackedWithUnits = new HashSet<>();
    for (final ProTerritory t : attackMap.values()) {
      alreadyAttackedWithUnits.addAll(t.getUnits());
      alreadyAttackedWithUnits.addAll(t.getAmphibAttackMap().keySet());
    }

    // Loop through all my bombard units and see which can bombard
    final Map<Unit, Set<Territory>> bombardOptions = new HashMap<>();
    for (final Unit u : bombardMap.keySet()) {

      // If already used to attack then ignore
      if (alreadyAttackedWithUnits.contains(u)) {
        continue;
      }

      // Find number of bombard options
      final Set<Territory> canBombardTerritories = new HashSet<>();
      for (final ProTerritory patd : prioritizedTerritories) {
        final List<Unit> defendingUnits = patd.getMaxEnemyDefenders(player);
        final boolean hasDefenders =
            defendingUnits.stream().anyMatch(Matches.unitIsInfrastructure().negate());
        if (bombardMap.get(u).contains(patd.getTerritory())
            && !patd.getTransportTerritoryMap().isEmpty()
            && hasDefenders
            && !u.isTransporting(proData.getUnitTerritory(u))) {
          canBombardTerritories.add(patd.getTerritory());
        }
      }
      if (!canBombardTerritories.isEmpty()) {
        bombardOptions.put(u, canBombardTerritories);
      }
    }

    // Loop through bombard units to see if any amphib battles need
    for (final Map.Entry<Unit, Set<Territory>> bombardOptionsEntry : bombardOptions.entrySet()) {
      final Unit unit = bombardOptionsEntry.getKey();
      // Find current land battle results for territories that unit can bombard
      Territory minWinTerritory = null;
      double minWinPercentage = Double.MAX_VALUE;
      Territory minBombardFromTerritory = null;
      for (final Territory t : bombardOptionsEntry.getValue()) {
        final ProTerritory patd = attackMap.get(t);
        final ProBattleResult result = getOrEstimateBattleResult(patd);
        if (result.getWinPercentage() < minWinPercentage
            || (!result.isHasLandUnitRemaining() && minWinTerritory == null)) {

          // Find territory to bombard from
          Territory bombardFromTerritory = null;
          for (final Territory unloadFromTerritory : patd.getTransportTerritoryMap().values()) {
            if (patd.getBombardOptionsMap().get(unit).contains(unloadFromTerritory)) {
              bombardFromTerritory = unloadFromTerritory;
            }
          }
          if (bombardFromTerritory != null) {
            minWinTerritory = t;
            minWinPercentage = result.getWinPercentage();
            minBombardFromTerritory = bombardFromTerritory;
          }
        }
      }
      if (minWinTerritory != null) {
        attackMap.get(minWinTerritory).getBombardTerritoryMap().put(unit, minBombardFromTerritory);
        attackMap.get(minWinTerritory).setBattleResult(null);
        sortedUnitAttackOptions.remove(unit);
        ProLogger.trace(
            "Adding bombard to "
                + minWinTerritory
                + ", units="
                + unit
                + ", bombardFrom="
                + minBombardFromTerritory);
      }
    }
    return sortedUnitAttackOptions;
  }

  /** The {@code attacks} each unit can reach, without the units that reach none. */
  private static Map<Unit, Set<Territory>> findAttackOptions(
      final Map<Unit, Set<Territory>> unitMoveMap, final List<ProTerritory> attacks) {
    final Map<Unit, Set<Territory>> attackOptions = new HashMap<>();
    for (final Map.Entry<Unit, Set<Territory>> entry : unitMoveMap.entrySet()) {
      final Set<Territory> canAttackTerritories = new HashSet<>();
      for (final ProTerritory patd : attacks) {
        if (entry.getValue().contains(patd.getTerritory())) {
          canAttackTerritories.add(patd.getTerritory());
        }
      }
      if (!canAttackTerritories.isEmpty()) {
        attackOptions.put(entry.getKey(), canAttackTerritories);
      }
    }
    return attackOptions;
  }

  /** Whether a land unit cheaper than {@code unit} can attack {@code t} and has no attack yet. */
  private boolean isCheaperLandUnitIdle(
      final Unit unit,
      final Territory t,
      final Map<Unit, Set<Territory>> attackOptions,
      final List<Unit> addedUnits) {
    return Matches.unitIsLand().test(unit)
        && attackOptions.entrySet().stream()
            .filter(option -> option.getValue().contains(t))
            .map(Map.Entry::getKey)
            .filter(Matches.unitIsLand())
            .filter(other -> !addedUnits.contains(other))
            .anyMatch(
                other ->
                    proData.getUnitValue(other.getType()) < proData.getUnitValue(unit.getType()));
  }

  /** Whether nothing defends the target and the enemy retakes it: units landed there are lost. */
  private boolean isLostEmptyLand(final ProTerritory patd) {
    return !patd.isCanHold()
        && patd.getMaxEnemyDefenders(player).stream()
            .noneMatch(ProMatches.unitIsEnemyAndNotInfa(player));
  }

  private void removeAttacksUntilCapitalCanBeHeld(
      final List<ProTerritory> prioritizedTerritories,
      final List<ProPurchaseOption> landPurchaseOptions) {

    ProLogger.info("Check capital defenses after attack moves");

    final Map<Territory, ProTerritory> attackMap =
        territoryManager.getAttackOptions().getTerritoryMap();

    final Territory myCapital = proData.getMyCapital();

    // Add max purchase defenders to capital for non-mobile factories (don't consider mobile
    // factories since they may move elsewhere)
    final List<Unit> placeUnits = new ArrayList<>();
    if (ProMatches.territoryHasNonMobileFactoryAndIsNotConqueredOwnedLand(player).test(myCapital)) {
      placeUnits.addAll(
          ProPurchaseUtils.findMaxPurchaseDefenders(
              proData, player, myCapital, landPurchaseOptions));
    }

    // Remove attack until capital can be defended
    while (true) {
      if (prioritizedTerritories.isEmpty()) {
        break;
      }

      // Determine max enemy counter attack units
      final List<Territory> territoriesToAttack = getTerritories(prioritizedTerritories);
      ProLogger.trace("Remaining territories to attack=" + territoriesToAttack);
      territoryManager.populateEnemyAttackOptions(territoriesToAttack, List.of(myCapital));
      final ProOtherMoveOptions enemyAttackOptions = territoryManager.getEnemyAttackOptions();
      if (enemyAttackOptions.getMax(myCapital) == null) {
        break;
      }

      // Find max remaining defenders
      final Set<Territory> territoriesAdjacentToCapital =
          data.getMap().getNeighbors(myCapital, Matches.territoryIsLand());
      final List<Unit> defenders = myCapital.getMatches(Matches.isUnitAllied(player));
      defenders.addAll(placeUnits);
      for (final Territory t : territoriesAdjacentToCapital) {
        defenders.addAll(t.getMatches(ProMatches.unitCanBeMovedAndIsOwnedLand(player, false)));
      }
      if (proData.isBeta()) {
        defenders.addAll(
            findUnitsBehindNeighbors(myCapital, territoriesAdjacentToCapital, territoriesToAttack));
      }
      for (final ProTerritory t : attackMap.values()) {
        defenders.removeAll(t.getUnits());
      }

      // Determine counter-attack results to see if I can hold it
      final Set<Unit> enemyAttackingUnits =
          new HashSet<>(enemyAttackOptions.getMax(myCapital).getMaxUnits());
      enemyAttackingUnits.addAll(enemyAttackOptions.getMax(myCapital).getMaxAmphibUnits());
      final ProBattleResult result =
          calc.estimateDefendBattleResults(
              proData,
              myCapital,
              enemyAttackingUnits,
              defenders,
              enemyAttackOptions.getMax(myCapital).getMaxBombardUnits());
      ProLogger.trace(
          "Current capital result hasLandUnitRemaining="
              + result.isHasLandUnitRemaining()
              + ", TUVSwing="
              + result.getTuvSwing()
              + ", defenders="
              + defenders.size()
              + ", attackers="
              + enemyAttackingUnits.size());

      // Hard Beta also counts the enemy armies that follow each other: the first can lose and still
      // leave too few defenders
      final boolean fallsToCombinedAttack =
          proData.isBeta()
              && !result.isHasLandUnitRemaining()
              && ProCaptureChainUtils.needsDefence(
                  proData,
                  myCapital,
                  ProCaptureChainUtils.runAndLog(
                      proData, calc, enemyAttackOptions, myCapital, defenders));

      // Determine attack that uses the most units per value from capital and remove it
      if (result.isHasLandUnitRemaining() || fallsToCombinedAttack) {
        final Territory maxTerritory =
            findAttackDrawingMostUnitsNear(myCapital, attackMap, proData::getUnitTerritory, null)
                .orElse(null);
        if (maxTerritory != null) {
          final ProTerritory patdMax = attackMap.get(maxTerritory);
          prioritizedTerritories.remove(patdMax);
          patdMax.getUnits().clear();
          patdMax.getAmphibAttackMap().clear();
          patdMax.setBattleResult(null);
          ProLogger.debug("Removing territory to try to hold capital: " + maxTerritory.getName());
        } else {
          break;
        }
      } else {
        ProLogger.debug("Can hold capital: " + myCapital.getName());
        break;
      }
    }
  }

  /**
   * My land units further from {@code capital} than its {@code neighbors} that can still reach it
   * after combat, through land we hold or take in {@code attacked} (eg: tanks two territories
   * away).
   */
  private List<Unit> findUnitsBehindNeighbors(
      final Territory capital, final Set<Territory> neighbors, final List<Territory> attacked) {
    final List<Unit> units = new ArrayList<>();
    for (final Territory t : proData.getMyUnitTerritories()) {
      if (t.equals(capital) || neighbors.contains(t)) {
        continue;
      }
      for (final Unit unit : t.getMatches(ProMatches.unitCanBeMovedAndIsOwnedLand(player, false))) {
        final Predicate<Territory> canMoveThrough =
            ProMatches.territoryCanMoveLandUnitsThroughIgnoreEnemyUnits(
                player, unit, t, false, List.of(), attacked);
        data.getMap()
            .getRouteForUnit(t, capital, canMoveThrough, unit, player)
            .filter(route -> route.getMovementCost(unit).compareTo(unit.getMovementLeft()) <= 0)
            .ifPresent(route -> units.add(unit));
      }
    }
    return units;
  }

  /**
   * The territory whose attack draws the most units per value from {@code capital} and the land
   * around it, or empty if no attack uses any. The recapture of {@code spared} is never picked.
   */
  static Optional<Territory> findAttackDrawingMostUnitsNear(
      final Territory capital,
      final Map<Territory, ProTerritory> attackMap,
      final Function<Unit, Territory> unitTerritory,
      final Territory spared) {
    final Set<Territory> territoriesNearCapital =
        new HashSet<>(capital.getData().getMap().getNeighbors(capital, Matches.territoryIsLand()));
    territoriesNearCapital.add(capital);
    double maxUnitsNearCapitalPerValue = 0.0;
    Territory maxTerritory = null;
    for (final Map.Entry<Territory, ProTerritory> attackEntry : attackMap.entrySet()) {
      final Territory t = attackEntry.getKey();
      if (t.equals(spared)) {
        continue;
      }
      int unitsNearCapital = 0;
      for (final Unit u : attackEntry.getValue().getUnits()) {
        if (territoriesNearCapital.contains(unitTerritory.apply(u))) {
          unitsNearCapital++;
        }
      }
      final double unitsNearCapitalPerValue = unitsNearCapital / attackEntry.getValue().getValue();
      ProLogger.trace(
          t.getName() + " has unit near capital per value: " + unitsNearCapitalPerValue);
      if (unitsNearCapitalPerValue > maxUnitsNearCapitalPerValue) {
        maxUnitsNearCapitalPerValue = unitsNearCapitalPerValue;
        maxTerritory = t;
      }
    }
    return Optional.ofNullable(maxTerritory);
  }

  /**
   * When retaking my capital, drops the other attacks that most draw units from around it until the
   * units that survive the retake plus the idle ones nearby hold it against the enemy's
   * counter-attack. The retake itself is kept even if that never succeeds: it still kills the
   * occupiers and restores income for a turn.
   *
   * <p>Without this the retake is an ordinary attack, and the units next to the capital leave on
   * other attacks, so the enemy retakes the capital and its treasury the next turn.
   */
  private void removeAttacksUntilRecapturedCapitalCanBeHeld(
      final List<ProTerritory> prioritizedTerritories) {

    final Territory myCapital = proData.getMyCapital();
    final Map<Territory, ProTerritory> attackMap =
        territoryManager.getAttackOptions().getTerritoryMap();
    final ProTerritory retake = attackMap.get(myCapital);
    if (retake == null || retake.getUnits().isEmpty() || !prioritizedTerritories.contains(retake)) {
      return;
    }
    ProLogger.info("Check retaken capital defenses after attack moves");

    final List<Unit> survivors =
        CollectionUtils.getMatches(
            calc.estimateAttackBattleResults(
                    proData,
                    myCapital,
                    retake.getUnits(),
                    retake.getMaxEnemyDefenders(player),
                    retake.getBombardTerritoryMap().keySet())
                .getAverageAttackersRemaining(),
            Matches.unitIsAir().negate());

    dropAttacksUntilCapitalHolds(
        myCapital,
        attackMap,
        prioritizedTerritories,
        proData::getUnitTerritory,
        attacks -> canHoldRetakenCapital(myCapital, attackMap, attacks, survivors));
  }

  private boolean canHoldRetakenCapital(
      final Territory myCapital,
      final Map<Territory, ProTerritory> attackMap,
      final List<ProTerritory> prioritizedTerritories,
      final List<Unit> survivors) {
    final List<Territory> territoriesToAttack = getTerritories(prioritizedTerritories);
    territoryManager.populateEnemyAttackOptions(territoriesToAttack, List.of(myCapital));
    final ProTerritory enemyAttack = territoryManager.getEnemyAttackOptions().getMax(myCapital);
    if (enemyAttack == null) {
      return true;
    }

    final List<Unit> defenders = new ArrayList<>();
    for (final Territory t : data.getMap().getNeighbors(myCapital, Matches.territoryIsLand())) {
      defenders.addAll(t.getMatches(ProMatches.unitCanBeMovedAndIsOwnedLand(player, false)));
    }
    for (final ProTerritory t : attackMap.values()) {
      defenders.removeAll(t.getUnits());
    }
    defenders.addAll(survivors);

    final Set<Unit> enemyAttackingUnits = new HashSet<>(enemyAttack.getMaxUnits());
    enemyAttackingUnits.addAll(enemyAttack.getMaxAmphibUnits());
    final ProBattleResult counterAttack =
        calc.calculateBattleResults(
            proData, myCapital, enemyAttackingUnits, defenders, enemyAttack.getMaxBombardUnits());
    return canHoldAgainstCounterAttack(myCapital, counterAttack);
  }

  /**
   * Drops the attacks that draw the most units from around {@code capital}, never its own retake,
   * until {@code capitalHolds} accepts the attacks left or no attack draws from around it.
   */
  static void dropAttacksUntilCapitalHolds(
      final Territory capital,
      final Map<Territory, ProTerritory> attackMap,
      final List<ProTerritory> prioritizedTerritories,
      final Function<Unit, Territory> unitTerritory,
      final Predicate<List<ProTerritory>> capitalHolds) {
    while (!capitalHolds.test(prioritizedTerritories)) {
      final Optional<Territory> toRemoveOptional =
          findAttackDrawingMostUnitsNear(capital, attackMap, unitTerritory, capital);
      if (toRemoveOptional.isEmpty()) {
        ProLogger.debug("Can't hold retaken capital: " + capital.getName());
        return;
      }
      final Territory toRemove = toRemoveOptional.get();
      final ProTerritory patdRemove = attackMap.get(toRemove);
      prioritizedTerritories.remove(patdRemove);
      patdRemove.getUnits().clear();
      patdRemove.getAmphibAttackMap().clear();
      patdRemove.setBattleResult(null);
      ProLogger.debug("Removing territory to try to hold retaken capital: " + toRemove.getName());
    }
    ProLogger.debug("Can hold retaken capital: " + capital.getName());
  }

  private void checkContestedSeaTerritories() {

    final Map<Territory, ProTerritory> attackMap =
        territoryManager.getAttackOptions().getTerritoryMap();

    for (final Territory t : proData.getMyUnitTerritories()) {
      if (t.isWater()
          && Matches.territoryHasEnemyUnits(player).test(t)
          && (attackMap.get(t) == null || attackMap.get(t).getUnits().isEmpty())) {

        // Move into random adjacent safe sea territory
        final Set<Territory> possibleMoveTerritories =
            data.getMap().getNeighbors(t, ProMatches.territoryCanMoveSeaUnitsThrough(player, true));
        if (!possibleMoveTerritories.isEmpty()) {
          final Territory moveToTerritory = CollectionUtils.getAny(possibleMoveTerritories);
          final List<Unit> mySeaUnits =
              t.getMatches(ProMatches.unitCanBeMovedAndIsOwnedSea(player, true));
          proData.getProTerritory(attackMap, moveToTerritory).addUnits(mySeaUnits);
          ProLogger.info(t + " is a contested territory so moving subs to " + moveToTerritory);
        }
      }
    }
  }

  private void logAttackMoves(final List<ProTerritory> prioritizedTerritories) {

    final Map<Territory, ProTerritory> attackMap =
        territoryManager.getAttackOptions().getTerritoryMap();

    // Print prioritization
    ProLogger.debug("Prioritized territories:");
    for (final ProTerritory attackTerritoryData : prioritizedTerritories) {
      ProLogger.trace(
          "  "
              + attackTerritoryData.getMaxBattleResult().getTuvSwing()
              + "  "
              + attackTerritoryData.getValue()
              + "  "
              + attackTerritoryData.getTerritory().getName());
    }

    // Print enemy territories with enemy units vs my units
    ProLogger.debug("Territories that can be attacked:");
    int count = 0;
    for (final Map.Entry<Territory, ProTerritory> attackEntry : attackMap.entrySet()) {
      final Territory t = attackEntry.getKey();
      count++;
      ProLogger.trace(count + ". ---" + t.getName());
      final Set<Unit> combinedUnits = new HashSet<>(attackEntry.getValue().getMaxUnits());
      combinedUnits.addAll(attackEntry.getValue().getMaxAmphibUnits());
      ProLogger.traceUnitCounts("  --- My max units ---", combinedUnits);
      ProLogger.traceUnitCounts(
          "  --- My max bombard units ---", attackEntry.getValue().getMaxBombardUnits());
      ProLogger.traceUnitCounts("  --- My actual units ---", attackEntry.getValue().getUnits());
      ProLogger.traceUnitCounts(
          "  --- Enemy units ---", attackEntry.getValue().getMaxEnemyDefenders(player));
      ProLogger.traceUnitCounts(
          "  --- Enemy Counter Attack Units ---", attackEntry.getValue().getMaxEnemyUnits());
      ProLogger.traceUnitCounts(
          "  --- Enemy Counter Bombard Units ---",
          attackEntry.getValue().getMaxEnemyBombardUnits());
    }
  }

  /**
   * Sends idle planes on a carrier to a battle on the coast beside it. They return to the carrier,
   * or to land, since only planes that can reach land have the attack among their options.
   */
  private void sendIdlePlanesFromCarriers() {
    joinSafeBattles(
        territoryManager.getAttackOptions().getTerritoryMap().values(),
        battle -> {
          final Territory t = battle.getTerritory();
          final Set<Territory> zones = data.getMap().getNeighbors(t, Matches.territoryIsWater());
          return CollectionUtils.getMatches(
              findIdlePlanes(t, battle.getUnits()),
              plane -> zones.contains(proData.getUnitTerritory(plane)));
        },
        data,
        player);
  }

  /**
   * Sends planes that {@code plan} leaves idle to a battle from which they can still fly on to
   * their place in {@code landings}, where the noncombat move wants them.
   */
  void sendIdlePlanesOnTheWay(
      final Map<Territory, ProTerritory> plan,
      final Map<Unit, Territory> landings,
      final GameData data,
      final GamePlayer player) {
    joinSafeBattles(
        plan.values(),
        battle -> {
          final Set<Unit> used = findAttackingUnits(plan.values());
          return CollectionUtils.getMatches(
              landings.keySet(),
              plane ->
                  !used.contains(plane)
                      // It would take paratroopers along
                      && !Matches.unitIsAirTransport().test(plane)
                      && canFlyBy(plane, battle.getTerritory(), landings.get(plane)));
        },
        data,
        player);
  }

  private boolean canFlyBy(final Unit plane, final Territory battle, final Territory landing) {
    final int toBattle =
        data.getMap()
            .getDistanceIgnoreEndForCondition(
                proData.getUnitTerritory(plane),
                battle,
                ProMatches.territoryCanMoveAirUnitsAndNoAa(data, player, true));
    final int toLanding =
        data.getMap()
            .getDistanceIgnoreEndForCondition(
                battle, landing, ProMatches.territoryCanMoveAirUnitsAndNoAa(data, player, false));
    return toBattle >= 0
        && toLanding >= 0
        && toBattle + toLanding <= plane.getMovementLeft().intValue();
  }

  /**
   * Adds idle planes to planned land battles that are no risk for them, most doubtful battle first,
   * so that bad dice cost less.
   */
  @VisibleForTesting
  void joinSafeBattles(
      final Collection<ProTerritory> attacks,
      final Function<ProTerritory, List<Unit>> findIdlePlanes,
      final GameData data,
      final GamePlayer player) {
    this.data = data;
    this.player = player;
    final List<ProTerritory> battles =
        CollectionUtils.getMatches(
            attacks,
            patd ->
                !patd.getTerritory().isWater()
                    && patd.getUnits().stream().anyMatch(Matches.unitIsLand())
                    && hasDefendersWithoutAa(patd)
                    && !canBeDisturbed(patd)
                    && !isSettled(patd, patd.getUnits()));
    battles.sort(
        Comparator.comparingDouble(
            patd -> simulateAttack(patd, patd.getUnits()).getCapturePercentage()));
    for (final ProTerritory battle : battles) {
      final List<Unit> idlePlanes = findIdlePlanes.apply(battle);
      idlePlanes.sort(Comparator.comparingInt(plane -> proData.getUnitValue(plane.getType())));
      final List<Unit> joining = new ArrayList<>();
      boolean isSafe = false;
      for (final Unit plane : idlePlanes) {
        joining.add(plane);
        isSafe = isSafeForPlanes(battle, joining);
        if (isSafe && isSettled(battle, with(battle.getUnits(), joining))) {
          break;
        }
      }
      if (isSafe) {
        ProLogger.debug("Idle planes " + joining + " join the attack on " + battle);
        battle.addUnits(joining);
        battle.setBattleResult(null);
      }
    }
  }

  /** Whether the enemy can scramble to the battle, or a sea battle decides if its units land. */
  private boolean canBeDisturbed(final ProTerritory patd) {
    final Set<Territory> places = new HashSet<>(patd.getTransportTerritoryMap().values());
    if (places.stream().anyMatch(Matches.territoryHasEnemyUnits(player))) {
      return true;
    }
    places.add(patd.getTerritory());
    return Properties.getScrambleRulesInEffect(data.getProperties())
        && !new ScrambleLogic(data, player, places)
            .getUnitsThatCanScrambleByDestination()
            .isEmpty();
  }

  /** Whether more planes would hardly add to the chance to capture. */
  private boolean isSettled(final ProTerritory battle, final List<Unit> attackers) {
    return ProBattleUtils.checkForOverwhelmingWin(
            battle.getTerritory(), attackers, battle.getMaxEnemyDefenders(player))
        && simulateAttack(battle, attackers).getCapturePercentage() >= SETTLED_CAPTURE;
  }

  /**
   * Whether land units cheaper than all of {@code planes}, sorted by value, take every hit of the
   * first round, after which the planes can retreat, or of the whole battle for a landing, which
   * the AI doesn't leave while a landed unit fights. It loses a plane rather than its last land
   * unit, so one has to be left.
   */
  private boolean isSafeForPlanes(final ProTerritory battle, final List<Unit> planes) {
    final int planeValue = proData.getUnitValue(planes.get(0).getType());
    final List<Unit> cheaperLandUnits =
        CollectionUtils.getMatches(
            battle.getUnits(),
            unit ->
                Matches.unitIsLand().test(unit)
                    && proData.getUnitValue(unit.getType()) < planeValue);
    if (battle.getAmphibAttackMap().isEmpty()) {
      final int maxHits =
          battle.getMaxEnemyDefenders(player).stream()
              .mapToInt(unit -> unit.getUnitAttachment().getDefenseRolls(unit.getOwner()))
              .sum();
      return cheaperLandUnits.size() > maxHits;
    }
    final List<Unit> attackers =
        with(cheaperLandUnits, CollectionUtils.getMatches(battle.getUnits(), Matches.unitIsAir()));
    return simulateAttack(battle, with(attackers, planes)).getCapturePercentage()
        >= MIN_SAFE_CAPTURE;
  }

  private static List<Territory> getTerritories(final List<ProTerritory> attacks) {
    return attacks.stream().map(ProTerritory::getTerritory).collect(Collectors.toList());
  }

  private boolean canAirSafelyLandAfterAttack(final Unit unit, final Territory t) {
    final boolean isAdjacentToAlliedFactory =
        Matches.territoryHasNeighborMatching(
                data.getMap(), ProMatches.territoryHasInfraFactoryAndIsAlliedLand(player))
            .test(t);
    final int range = unit.getMovementLeft().intValue();
    final int distance =
        data.getMap()
            .getDistanceIgnoreEndForCondition(
                proData.getUnitTerritory(unit),
                t,
                ProMatches.territoryCanMoveAirUnitsAndNoAa(data, player, true));
    final boolean usesMoreThanHalfOfRange = distance > range / 2;
    return isAdjacentToAlliedFactory || !usesMoreThanHalfOfRange;
  }
}
