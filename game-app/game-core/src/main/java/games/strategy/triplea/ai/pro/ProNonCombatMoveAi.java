package games.strategy.triplea.ai.pro;

import static games.strategy.triplea.ai.pro.util.ProUtils.summarizeUnits;
import static java.util.function.Predicate.not;

import com.google.common.base.Preconditions;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.util.BreadthFirstSearch;
import games.strategy.triplea.Constants;
import games.strategy.triplea.Properties;
import games.strategy.triplea.ai.pro.data.ProBattleResult;
import games.strategy.triplea.ai.pro.data.ProMyMoveOptions;
import games.strategy.triplea.ai.pro.data.ProOtherMoveOptions;
import games.strategy.triplea.ai.pro.data.ProPlaceTerritory;
import games.strategy.triplea.ai.pro.data.ProPurchaseOption;
import games.strategy.triplea.ai.pro.data.ProPurchaseTerritory;
import games.strategy.triplea.ai.pro.data.ProTerritory;
import games.strategy.triplea.ai.pro.data.ProTerritoryManager;
import games.strategy.triplea.ai.pro.data.ProTransport;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProBattleUtils;
import games.strategy.triplea.ai.pro.util.ProCaptureChainUtils;
import games.strategy.triplea.ai.pro.util.ProMatches;
import games.strategy.triplea.ai.pro.util.ProMoveUtils;
import games.strategy.triplea.ai.pro.util.ProNationalObjectiveUtils;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.ai.pro.util.ProPurchaseUtils;
import games.strategy.triplea.ai.pro.util.ProRepairUtils;
import games.strategy.triplea.ai.pro.util.ProSeaBlockerUtils;
import games.strategy.triplea.ai.pro.util.ProSortMoveOptionsUtils;
import games.strategy.triplea.ai.pro.util.ProTerritoryValueUtils;
import games.strategy.triplea.ai.pro.util.ProTransportPlanner;
import games.strategy.triplea.ai.pro.util.ProTransportUtils;
import games.strategy.triplea.ai.pro.util.ProUtils;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.delegate.AbstractMoveDelegate;
import games.strategy.triplea.delegate.GameStepPropertiesHelper;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.data.MoveValidationResult;
import games.strategy.triplea.delegate.move.validation.MoveValidator;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.util.TuvUtils;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import org.apache.commons.lang3.mutable.MutableObject;
import org.triplea.java.collections.CollectionUtils;

/** Pro non-combat move AI. */
class ProNonCombatMoveAi {
  private static final Predicate<Unit> IS_WARSHIP =
      Matches.unitIsSea().and(Matches.unitIsNotSeaTransport());
  private static final int NO_ROUTE = Integer.MAX_VALUE;
  // Up to here the fight is about even, so an outmatched fleet makes a last stand.
  private static final double LAST_STAND_ENEMY_WIN_PERCENTAGE = 60;
  private static final int MAX_TRIP_TURNS = 4;
  // Enough to block a territory that falls anyway and make the enemy commit to it
  private static final int MAX_GUARDS_OF_LOST_LAND = 2;

  private final ProOddsCalculator calc;
  private final ProData proData;
  private GameData data;
  private GamePlayer player;
  private Map<Unit, Territory> unitTerritoryMap;
  private ProTerritoryManager territoryManager;
  private Map<Territory, Double> coastValues = Map.of();
  private Map<Territory, List<Unit>> unitsToPlace = Map.of();
  private Set<Unit> strandedPlanes = Set.of();
  private final ProCaptureChainUtils.Cache chains = new ProCaptureChainUtils.Cache();

  ProNonCombatMoveAi(final AbstractProAi ai) {
    calc = ai.getCalc();
    proData = ai.getProData();
  }

  Map<Territory, ProTerritory> simulateNonCombatMove(final IMoveDelegate moveDel) {
    return doNonCombatMove(null, null, moveDel);
  }

  Map<Territory, ProTerritory> doNonCombatMove(
      final Map<Territory, ProTerritory> initialFactoryMoveMap,
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final IMoveDelegate moveDel) {
    ProLogger.info("Starting non-combat move phase");
    chains.clear();

    // Current data at the start of non-combat move
    data = proData.getData();
    player = proData.getPlayer();
    unitTerritoryMap = proData.getUnitTerritoryMap();
    // Note: On maps that have a single move phase, this function may be called with this true.
    final boolean isCombatMove = GameStepPropertiesHelper.isCombatMove(data);

    strandedPlanes = Set.of();
    Map<Territory, ProTerritory> factoryMoveMap =
        planMoves(initialFactoryMoveMap, purchaseTerritories, isCombatMove);
    strandedPlanes = proData.isBeta() ? findStrandedPlanes() : Set.of();
    if (!strandedPlanes.isEmpty()) {
      final ProTerritoryManager firstPlan = territoryManager;
      final Map<Territory, ProTerritory> secondFactoryMoveMap =
          planMoves(initialFactoryMoveMap, purchaseTerritories, isCombatMove);
      final Set<Unit> stillStranded = findStrandedPlanes();
      ProLogger.debug("Stranded planes: " + strandedPlanes + ", with carriers: " + stillStranded);
      if (stillStranded.size() < strandedPlanes.size()) {
        factoryMoveMap = secondFactoryMoveMap;
      } else {
        territoryManager = firstPlan;
      }
    }

    // Calculate move routes and perform moves
    doMove(
        isCombatMove, territoryManager.getDefendOptions().getTerritoryMap(), moveDel, data, player);

    // Log results
    ProLogger.info("Logging results");
    logAttackMoves(List.copyOf(territoryManager.getDefendOptions().getTerritoryMap().values()));

    territoryManager = null;
    return factoryMoveMap;
  }

  /** The planes left without a task that can only land on a carrier. */
  private Set<Unit> findStrandedPlanes() {
    final Map<Unit, Set<Territory>> unassigned =
        territoryManager.getDefendOptions().getUnitMoveMap();
    return unassigned.keySet().stream()
        .filter(Matches.unitCanLandOnCarrier().and(Matches.unitHasMoved()))
        .filter(plane -> unassigned.get(plane).stream().allMatch(Territory::isWater))
        .collect(Collectors.toSet());
  }

  private Map<Territory, ProTerritory> planMoves(
      final Map<Territory, ProTerritory> initialFactoryMoveMap,
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final boolean isCombatMove) {
    territoryManager = new ProTerritoryManager(calc, proData);

    // Find the max number of units that can move to each allied territory
    territoryManager.populateDefenseOptions(new ArrayList<>());

    // Find number of units in each move territory that can't move and all infra units
    findUnitsThatCantMove(purchaseTerritories, proData.getPurchaseOptions().getLandOptions());
    final Map<Unit, Set<Territory>> infraUnitMoveMap = findInfraUnitsThatCanMove();

    // Try to have one land unit in each territory that is bordering an enemy territory
    final List<Territory> movedOneDefenderToTerritories =
        moveOneDefenderToLandTerritoriesBorderingEnemy();

    // Determine max enemy attack units and if territories can be held
    territoryManager.populateEnemyAttackOptions(
        movedOneDefenderToTerritories, territoryManager.getDefendTerritories());
    determineIfMoveTerritoriesCanBeHeld();

    // Prioritize territories to defend
    Map<Territory, ProTerritory> factoryMoveMap = initialFactoryMoveMap;
    final List<ProTerritory> prioritizedTerritories = prioritizeDefendOptions(factoryMoveMap);

    if (proData.isBeta()) {
      sendCarriersToPlanes();
      leaveOneDefenderOnCoastsInReachOfLandings();
    }

    // Determine which territories to defend and how many units each one needs
    final Territory myCapital = proData.getMyCapital();
    int enemyDistanceToMyCapital = Integer.MAX_VALUE;
    if (myCapital != null) {
      enemyDistanceToMyCapital =
          ProUtils.getClosestEnemyLandTerritoryDistance(data, player, myCapital);
      if (proData.isBeta() && enemyDistanceToMyCapital < 0) {
        moveOutmatchedFleetTowardFriendlyNavy(isCombatMove);
      }
      moveUnitsToDefendTerritories(isCombatMove, prioritizedTerritories, enemyDistanceToMyCapital);
    }

    if (proData.isBeta()) {
      stayWithAlliedPlanes();
      moveSeaBlockers();
    }

    // Copy data in case capital defense needs increased
    final ProTerritoryManager territoryManagerCopy =
        new ProTerritoryManager(calc, proData, territoryManager);

    // Get list of territories that can't be held and find move value for each territory
    final List<Territory> territoriesThatCantBeHeld = territoryManager.getCantHoldTerritories();
    final Map<Territory, Double> territoryValueMap =
        ProTerritoryValueUtils.findTerritoryValues(
            proData,
            player,
            territoriesThatCantBeHeld,
            List.of(),
            new HashSet<>(territoryManager.getDefendTerritories()));
    final Map<Territory, Double> seaTerritoryValueMap =
        ProTerritoryValueUtils.findSeaTerritoryValues(
            proData, player, territoriesThatCantBeHeld, territoryManager.getDefendTerritories());
    if (proData.isBeta()) {
      coastValues =
          ProTerritoryValueUtils.findTerritoryValues(
              proData, player, territoriesThatCantBeHeld, List.of(), findAlliedCoasts());
      unitsToPlace = findUnitsToPlace(purchaseTerritories);
    }
    final Map<Territory, Double> evaderSeaValueMap =
        proData.isBeta() ? findEvaderSeaValues(territoriesThatCantBeHeld) : Map.of();
    Map<Territory, ProTerritory> moveMap = territoryManager.getDefendOptions().getTerritoryMap();

    // Use loop to ensure capital is protected after moves
    if (myCapital != null) {
      int defenseRange = -1;
      while (true) {
        // Add value to territories near capital if necessary
        Predicate<Territory> canMove = ProMatches.territoryCanMoveLandUnits(player, isCombatMove);
        for (final Territory t : territoryManager.getDefendTerritories()) {
          double value = territoryValueMap.get(t);
          final int distance = data.getMap().getDistance(myCapital, t, canMove);
          if (distance >= 0 && distance <= defenseRange) {
            value *= 10;
          }
          moveMap.get(t).setValue(value);
          if (t.isWater()) {
            moveMap.get(t).setSeaValue(seaTerritoryValueMap.get(t));
          }
        }

        moveUnitsToBestTerritories(isCombatMove, evaderSeaValueMap);

        // Check if capital has local land superiority
        ProLogger.info(
            "Checking if capital has local land superiority with enemyDistanceToMyCapital="
                + enemyDistanceToMyCapital);
        if (enemyDistanceToMyCapital >= 2
            && enemyDistanceToMyCapital <= 3
            && defenseRange == -1
            && !ProBattleUtils.territoryHasLocalLandSuperiorityAfterMoves(
                proData, myCapital, enemyDistanceToMyCapital, player, moveMap)) {
          defenseRange = enemyDistanceToMyCapital - 1;
          territoryManager = territoryManagerCopy;
          moveMap = territoryManager.getDefendOptions().getTerritoryMap();
          ProLogger.debug(
              "Capital doesn't have local land superiority so setting defensive stance");
        } else {
          break;
        }
      }
    } else {
      moveUnitsToBestTerritories(isCombatMove, evaderSeaValueMap);
    }

    // Determine where to move infra units
    factoryMoveMap = moveInfraUnits(isCombatMove, factoryMoveMap, infraUnitMoveMap);

    // Log a warning if any units not assigned to a territory (skip infrastructure for now)
    for (final Unit u : territoryManager.getDefendOptions().getUnitMoveMap().keySet()) {
      if (Matches.unitIsInfrastructure().negate().test(u)) {
        ProLogger.warn(
            player
                + ": "
                + unitTerritoryMap.get(u)
                + " has unmoved unit: "
                + u
                + " with options: "
                + territoryManager.getDefendOptions().getUnitMoveMap().get(u));
      }
    }

    return factoryMoveMap;
  }

  void doMove(
      final boolean isCombatMove,
      final Map<Territory, ProTerritory> moveMap,
      final IMoveDelegate moveDel,
      final GameData data,
      final GamePlayer player) {
    this.data = data;
    this.player = player;

    // Calculate move routes and perform moves
    ProMoveUtils.doMove(
        proData, ProMoveUtils.calculateMoveRoutes(proData, player, moveMap, isCombatMove), moveDel);

    // Calculate amphib move routes and perform moves
    ProMoveUtils.doMove(
        proData,
        ProMoveUtils.calculateAmphibRoutes(proData, player, moveMap, isCombatMove),
        moveDel);
  }

  private void findUnitsThatCantMove(
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final List<ProPurchaseOption> landPurchaseOptions) {
    ProLogger.info("Find units that can't move");

    Map<Territory, ProTerritory> moveMap = territoryManager.getDefendOptions().getTerritoryMap();
    Map<Unit, Set<Territory>> unitMoveMap = territoryManager.getDefendOptions().getUnitMoveMap();

    // Add all units that can't move (to be consumed, allied units, 0 move units, etc)
    for (final Territory t : moveMap.keySet()) {
      final ProTerritory proTerritory = moveMap.get(t);
      Preconditions.checkState(proTerritory.getCantMoveUnits().isEmpty());
      final Collection<Unit> cantMoveUnits =
          t.getMatches(
              ProMatches.unitCantBeMovedAndIsAlliedDefender(player, t)
                  .or(proData.getUnitsToBeConsumed()::contains));
      proTerritory.addCantMoveUnits(cantMoveUnits);
    }

    // Add all units that only have 1 move option and can't be transported
    for (final Iterator<Unit> it = unitMoveMap.keySet().iterator(); it.hasNext(); ) {
      final Unit u = it.next();
      final Set<Territory> territories = unitMoveMap.get(u);
      if (territories.size() == 1) {
        final Territory onlyTerritory = CollectionUtils.getAny(territories);
        if (onlyTerritory.equals(unitTerritoryMap.get(u))
            && !canPotentiallyBeTransported(onlyTerritory)) {
          moveMap.get(onlyTerritory).addCantMoveUnit(u);
          it.remove();
        } else if (proData.isBeta() && Matches.unitIsAir().test(u) && !onlyTerritory.isWater()) {
          // A plane with one landing place left is a loss there unless land units hold it
          moveMap.get(onlyTerritory).addCantMoveUnit(u);
          moveMap.get(onlyTerritory).addUnit(u);
          it.remove();
        }
      }
    }

    // Check if purchase units are known yet
    if (purchaseTerritories != null) {
      // Add all units that will be purchased
      for (final ProPurchaseTerritory ppt : purchaseTerritories.values()) {
        for (final ProPlaceTerritory placeTerritory : ppt.getCanPlaceTerritories()) {
          final Territory t = placeTerritory.getTerritory();
          if (moveMap.get(t) != null) {
            moveMap.get(t).addCantMoveUnits(placeTerritory.getPlaceUnits());
          }
        }
      }
    } else {
      // Add max defenders that can be purchased to each territory
      for (final Territory t : moveMap.keySet()) {
        if (ProMatches.territoryHasNonMobileFactoryAndIsNotConqueredOwnedLand(player).test(t)) {
          List<Unit> defendersToPurchase =
              ProPurchaseUtils.findMaxPurchaseDefenders(proData, player, t, landPurchaseOptions);
          moveMap.get(t).addCantMoveUnits(defendersToPurchase);
        }
      }
    }

    // Log can't move units per territory
    for (final Territory t : moveMap.keySet()) {
      if (!moveMap.get(t).getCantMoveUnits().isEmpty()) {
        ProLogger.trace(t + " has units that can't move: " + moveMap.get(t).getCantMoveUnits());
      }
    }
  }

  private Map<Unit, Set<Territory>> findInfraUnitsThatCanMove() {
    ProLogger.info("Find non-combat infra units that can move");

    Map<Unit, Set<Territory>> unitMoveMap = territoryManager.getDefendOptions().getUnitMoveMap();

    // Add all units that are infra
    final Map<Unit, Set<Territory>> infraUnitMoveMap = new HashMap<>();
    for (final Iterator<Unit> it = unitMoveMap.keySet().iterator(); it.hasNext(); ) {
      final Unit u = it.next();
      if (ProMatches.unitCanBeMovedAndIsOwned(player).test(u)
          && Matches.unitIsInfrastructure().test(u)) {
        infraUnitMoveMap.put(u, unitMoveMap.get(u));
        ProLogger.trace(u + " is infra unit with move options: " + unitMoveMap.get(u));
        it.remove();
      }
    }
    return infraUnitMoveMap;
  }

  private boolean canPotentiallyBeTransported(Territory unitTerritory) {
    final List<ProTransport> transportMapList =
        territoryManager.getDefendOptions().getTransportList();
    for (final ProTransport pad : transportMapList) {
      for (final Territory t : pad.getTransportMap().keySet()) {
        if (pad.getTransportMap().get(t).contains(unitTerritory)) {
          return true;
        }
      }
      for (final Territory t : pad.getSeaTransportMap().keySet()) {
        if (pad.getSeaTransportMap().get(t).contains(unitTerritory)) {
          return true;
        }
      }
    }
    return false;
  }

  private List<Territory> moveOneDefenderToLandTerritoriesBorderingEnemy() {

    ProLogger.info("Determine which territories to defend with one land unit");

    Map<Territory, ProTerritory> moveMap = territoryManager.getDefendOptions().getTerritoryMap();
    Map<Unit, Set<Territory>> unitMoveMap = territoryManager.getDefendOptions().getUnitMoveMap();

    // Find land territories with no can't move units and adjacent to enemy land units
    final List<Territory> territoriesToDefendWithOneUnit = new ArrayList<>();
    final Predicate<Unit> alliedAndNotInfra = ProMatches.unitIsAlliedLandAndNotInfra(player);
    final Predicate<Territory> hasNeighborOwnedByEnemyWithLandUnit =
        ProMatches.territoryHasNeighborOwnedByAndHasLandUnit(
            data.getMap(), ProUtils.getPotentialEnemyPlayers(player));
    for (final Territory t : moveMap.keySet()) {
      if (t.isWater()) {
        continue;
      }
      final boolean hasAlliedLandUnits =
          moveMap.get(t).getCantMoveUnits().stream().anyMatch(alliedAndNotInfra);
      if (!hasAlliedLandUnits && hasNeighborOwnedByEnemyWithLandUnit.test(t)) {
        territoriesToDefendWithOneUnit.add(t);
      }
    }

    // Sort units by number of defend options and cost
    final Map<Unit, Set<Territory>> sortedUnitMoveOptions =
        ProSortMoveOptionsUtils.sortUnitMoveOptions(proData, unitMoveMap);

    // Set unit with the fewest move options in each territory
    final List<Territory> defendedTerritories = new ArrayList<>();
    for (final Unit unit : sortedUnitMoveOptions.keySet()) {
      if (Matches.unitIsLand().test(unit)) {
        for (final Territory t : sortedUnitMoveOptions.get(unit)) {
          final int unitValue = proData.getUnitValue(unit.getType());
          final int production =
              TerritoryAttachment.getProduction(t)
                  + (int) Math.round(ProNationalObjectiveUtils.value(proData, player, t));

          // Only defend territories that either already have units (avoid abandoning territories)
          // or where unit value is less than production + 3 (avoid sacrificing expensive units to
          // block)
          if (territoriesToDefendWithOneUnit.contains(t)
              && (unitValue <= (production + 3)
                  || Matches.territoryHasUnitsOwnedBy(player).test(t))) {
            moveMap.get(t).addUnit(unit);
            unitMoveMap.remove(unit);
            territoriesToDefendWithOneUnit.remove(t);
            // Enemies in a contested territory can still attack from it
            if (Matches.territoryHasNoEnemyUnits(player).test(t)) {
              defendedTerritories.add(t);
            }
            ProLogger.debug(t + ", added one land unit: " + unit);
            break;
          }
        }
        if (territoriesToDefendWithOneUnit.isEmpty()) {
          break;
        }
      }
    }

    // Only return territories that received a defender
    return defendedTerritories;
  }

  /**
   * Parks the cheapest free warship in a sea zone that cuts every enemy transport route to an own
   * or allied land territory the enemy can take only with its amphibious units.
   */
  private void moveSeaBlockers() {
    final Map<Territory, ProTerritory> moveMap =
        territoryManager.getDefendOptions().getTerritoryMap();
    final Map<Unit, Set<Territory>> unitMoveMap =
        territoryManager.getDefendOptions().getUnitMoveMap();
    final ProOtherMoveOptions enemyAttackOptions = territoryManager.getEnemyAttackOptions();
    final Map<Unit, Territory> enemyTransports =
        ProSeaBlockerUtils.findEnemyTransportsWithCargo(data, player);
    if (enemyTransports.isEmpty()) {
      return;
    }
    final Map<Territory, Double> targets =
        ProSeaBlockerUtils.findAmphibOnlyTargets(
            proData,
            calc,
            enemyAttackOptions,
            moveMap.keySet(),
            t -> moveMap.get(t).getAllDefenders());
    ProLogger.debug("Sea blocker targets: " + targets);
    final Set<Territory> blocks = new HashSet<>();
    for (final Map.Entry<Territory, Double> target : targets.entrySet()) {
      if (!ProSeaBlockerUtils.canUnloadAt(data, enemyTransports, target.getKey(), blocks)) {
        continue; // already blocked
      }
      Unit bestShip = null;
      Territory bestZone = null;
      double bestCost = Double.MAX_VALUE;
      for (final Map.Entry<Unit, Set<Territory>> e : unitMoveMap.entrySet()) {
        final Unit u = e.getKey();
        if (!u.getOwner().equals(player)
            || !Matches.unitIsSea().test(u)
            || Matches.unitIsSeaTransport().test(u)
            || Matches.unitIsCarrier().test(u)) {
          continue;
        }
        for (final Territory z : e.getValue()) {
          if (!z.isWater() || enemyTransports.containsValue(z)) {
            continue;
          }
          final Set<Territory> withZone = new HashSet<>(blocks);
          withZone.add(z);
          if (ProSeaBlockerUtils.canUnloadAt(data, enemyTransports, target.getKey(), withZone)) {
            continue;
          }
          // Only a blocker the enemy can't sink: other units follow it into the zone
          final ProTerritory enemyMaxAtZone = enemyAttackOptions.getMax(z);
          if (enemyMaxAtZone != null
              && ProBattleUtils.estimateStrengthDifference(
                      z, new ArrayList<>(enemyMaxAtZone.getMaxUnits()), List.of(u))
                  >= 50) {
            continue;
          }
          final double cost = proData.getUnitValue(u.getType());
          if (cost < bestCost) {
            bestCost = cost;
            bestShip = u;
            bestZone = z;
          }
        }
      }
      if (bestShip == null) {
        continue;
      }
      moveMap.get(bestZone).addUnit(bestShip);
      unitMoveMap.remove(bestShip);
      blocks.add(bestZone);
      ProLogger.debug(
          "Sea blocker: " + bestShip + " blocks " + bestZone + " to protect " + target.getKey());
    }
  }

  /**
   * Keeps the cheapest land unit in each own territory that a landing could otherwise walk into, so
   * that taking it costs the enemy more than one unit. Only where a turn's income pays for the
   * unit: it's likely lost, and elsewhere it does more with its army.
   */
  private void leaveOneDefenderOnCoastsInReachOfLandings() {
    final Map<Territory, ProTerritory> moveMap =
        territoryManager.getDefendOptions().getTerritoryMap();
    final Map<Unit, Set<Territory>> unitMoveMap =
        territoryManager.getDefendOptions().getUnitMoveMap();
    for (final Map.Entry<Territory, ProTerritory> e : moveMap.entrySet()) {
      final Territory t = e.getKey();
      final ProTerritory enemyMax = territoryManager.getEnemyAttackOptions().getMax(t);
      if (!Matches.isTerritoryOwnedBy(player).test(t)
          || enemyMax == null
          || enemyMax.getMaxAmphibUnits().isEmpty()
          || e.getValue().getAllDefenders().stream()
              .anyMatch(ProMatches.unitIsAlliedLandAndNotInfra(player))) {
        continue;
      }
      final int income =
          TerritoryAttachment.getProduction(t)
              + (int) Math.round(ProNationalObjectiveUtils.value(proData, player, t));
      if (income <= 0) {
        continue;
      }
      unitMoveMap.keySet().stream()
          .filter(Matches.unitIsLand().and(t.getUnits()::contains))
          .filter(u -> proData.getUnitValue(u.getType()) <= income)
          .min(Comparator.comparingInt(u -> proData.getUnitValue(u.getType())))
          .ifPresent(
              u -> {
                e.getValue().addUnit(u);
                unitMoveMap.remove(u);
                ProLogger.debug(t + ", keeps one land unit against landings: " + u);
              });
    }
  }

  /**
   * Keeps land units where they stand beside allied planes, which can't move before the enemy's
   * turn, if the enemy then gains less there: the fewest that bring its gain down furthest.
   */
  private void stayWithAlliedPlanes() {
    final Map<Unit, Set<Territory>> unitMoveMap =
        territoryManager.getDefendOptions().getUnitMoveMap();
    for (final ProTerritory patd : territoryManager.getDefendOptions().getTerritoryMap().values()) {
      final Territory t = patd.getTerritory();
      if (t.isWater()
          || patd.getMaxEnemyUnits().isEmpty()
          || patd.getCantMoveUnits().stream()
              .noneMatch(Matches.unitIsAir().and(Matches.unitIsOwnedBy(player).negate()))) {
        continue;
      }
      final Collection<Unit> defenders = patd.getAllDefenders();
      double leastGain = findEnemyGain(patd, defenders);
      final List<Unit> candidates =
          CollectionUtils.getMatches(
              t.getUnits(), Matches.unitIsLand().and(unitMoveMap::containsKey));
      candidates.sort(Comparator.comparingInt(u -> proData.getUnitValue(u.getType())));
      List<Unit> staying = List.of();
      for (int i = 0; i < candidates.size() && leastGain > 0; i++) {
        defenders.add(candidates.get(i));
        final double gain = findEnemyGain(patd, defenders);
        ProLogger.trace(t + ", enemy gain=" + gain + " with " + (i + 1) + " of my land units");
        if (gain < leastGain) {
          leastGain = gain;
          staying = candidates.subList(0, i + 1);
        }
      }
      if (!staying.isEmpty()) {
        ProLogger.debug(t + ", these stay with allied planes: " + summarizeUnits(staying));
        patd.addUnits(staying);
        unitMoveMap.keySet().removeAll(staying);
      }
    }
  }

  /**
   * When the main fleet would lose to the strongest enemy fleet in reach, sails the whole navy one
   * turn toward the strongest other friendly navy, to the least dangerous zone on the way. For a
   * power that can only be attacked from the sea. The warships make a last stand instead if my next
   * build makes the fight about even, or if a landing next to them would take my capital.
   */
  private void moveOutmatchedFleetTowardFriendlyNavy(final boolean isCombatMove) {
    final Optional<Territory> mainFleetZone = findStrongestNavy(Matches.unitIsOwnedBy(player));
    if (mainFleetZone.isEmpty()) {
      return;
    }
    final Territory home = mainFleetZone.get();
    final Map<Unit, Set<Territory>> shipMoveMap = new HashMap<>();
    shipMoveMap.putAll(territoryManager.getDefendOptions().getUnitMoveMap());
    shipMoveMap.putAll(territoryManager.getDefendOptions().getTransportMoveMap());
    final List<Unit> ships =
        home.getMatches(
            Matches.unitIsSea()
                .and(Matches.unitIsOwnedBy(player))
                .and(u -> shipMoveMap.getOrDefault(u, Set.of()).size() > 1));
    if (ships.stream().noneMatch(IS_WARSHIP) || !isOutmatched(home, List.of())) {
      return;
    }
    if (!isOutmatched(home, findNextFleetBuildNextTo(home)) || guardsCapital(home)) {
      final List<Unit> fleet =
          findFleetSailingTo(home, CollectionUtils.getMatches(ships, IS_WARSHIP));
      ProLogger.info("Last stand in " + home + ": " + summarizeUnits(fleet));
      fleet.forEach(unit -> assignToFleet(unit, home));
      return;
    }

    final Predicate<Territory> canSail =
        ProMatches.territoryCanMoveSeaUnitsThrough(player, isCombatMove);
    final Optional<Territory> friendlyNavy =
        findStrongestNavy(
            Matches.alliedUnit(player),
            z -> !z.equals(home) && findSailingDistance(home, z, canSail, ships) < NO_ROUTE);
    if (friendlyNavy.isEmpty()) {
      return;
    }
    final int distance = findSailingDistance(home, friendlyNavy.get(), canSail, ships);
    final Set<Territory> refuges = new HashSet<>(shipMoveMap.get(ships.getFirst()));
    ships.forEach(ship -> refuges.retainAll(shipMoveMap.get(ship)));
    refuges.removeIf(z -> findSailingDistance(z, friendlyNavy.get(), canSail, ships) >= distance);
    final Map<Territory, Double> enemyWinPercentages = new HashMap<>();
    for (final Territory z : refuges) {
      final List<Unit> defenders = findFleetSailingTo(z, ships);
      defenders.addAll(
          territoryManager.getDefendOptions().getTerritoryMap().get(z).getCantMoveUnits());
      enemyWinPercentages.put(z, findEnemyWinPercentage(z, List.of(), defenders));
    }
    refuges.stream()
        .filter(z -> enemyWinPercentages.get(z) < 100 - proData.getMinWinPercentage())
        .min(
            Comparator.<Territory>comparingDouble(enemyWinPercentages::get)
                .thenComparingInt(z -> findSailingDistance(z, friendlyNavy.get(), canSail, ships)))
        .ifPresent(
            refuge -> {
              final List<Unit> fleet = findFleetSailingTo(refuge, ships);
              ProLogger.info(
                  String.format(
                      "Outmatched fleet leaves %s for %s, toward the navy in %s: %s",
                      home, refuge, friendlyNavy.get(), summarizeUnits(fleet)));
              fleet.forEach(unit -> assignToFleet(unit, refuge));
            });
  }

  private Optional<Territory> findStrongestNavy(final Predicate<Unit> owner) {
    return findStrongestNavy(owner, z -> true);
  }

  private Optional<Territory> findStrongestNavy(
      final Predicate<Unit> owner, final Predicate<Territory> condition) {
    final Predicate<Unit> warship = IS_WARSHIP.and(owner);
    return data.getMap().getTerritories().stream()
        .filter(z -> z.isWater() && z.anyUnitsMatch(warship))
        .filter(condition)
        .max(
            Comparator.comparingInt(
                z -> TuvUtils.getTuv(z.getMatches(warship), proData.getUnitValueMap())));
  }

  /** Whether the enemy's attack plus its next build beats my best defence plus {@code myBuild}. */
  private boolean isOutmatched(final Territory home, final List<Unit> myBuild) {
    final ProTerritory attack = territoryManager.getEnemyAttackOptions().getMax(home);
    if (attack == null || attack.getMaxUnits().stream().noneMatch(IS_WARSHIP)) {
      return false;
    }
    final GamePlayer enemy = CollectionUtils.getAny(attack.getMaxUnits()).getOwner();
    final List<Unit> defenders =
        territoryManager.getDefendOptions().getTerritoryMap().get(home).getMaxDefenders();
    defenders.removeAll(ProTransportUtils.getAirThatCantLandOnCarrier(player, home, defenders));
    defenders.addAll(myBuild);
    final double enemyWinPercentage =
        findEnemyWinPercentage(
            home,
            ProPurchaseUtils.findBestFleet(
                enemy, enemy.getResources().getQuantity(Constants.PUS), data),
            defenders);
    ProLogger.debug("Main fleet in " + home + ", enemy win%=" + enemyWinPercentage);
    return enemyWinPercentage > LAST_STAND_ENEMY_WIN_PERCENTAGE;
  }

  private List<Unit> findNextFleetBuildNextTo(final Territory zone) {
    return data.getMap()
            .getNeighbors(zone, ProMatches.territoryHasFactoryAndIsNotConqueredOwnedLand(player))
            .isEmpty()
        ? List.of()
        : ProPurchaseUtils.findBestFleet(
            player, (int) ProUtils.getPlayerProduction(player, data), data);
  }

  /** Whether {@code home} borders my capital and only a landing from the sea would take it. */
  private boolean guardsCapital(final Territory home) {
    final Territory capital = proData.getMyCapital();
    final Map<Territory, ProTerritory> moveMap =
        territoryManager.getDefendOptions().getTerritoryMap();
    return moveMap.containsKey(capital)
        && data.getMap().getNeighbors(home).contains(capital)
        && !ProSeaBlockerUtils.findAmphibOnlyTargets(
                proData,
                calc,
                territoryManager.getEnemyAttackOptions(),
                List.of(capital),
                t -> moveMap.get(t).getMaxDefenders())
            .isEmpty();
  }

  private double findEnemyWinPercentage(
      final Territory zone, final List<Unit> enemyBuild, final List<Unit> defenders) {
    final ProTerritory attack = territoryManager.getEnemyAttackOptions().getMax(zone);
    if (attack == null) {
      return 0;
    }
    final List<Unit> attackers = new ArrayList<>(attack.getMaxUnits());
    attackers.addAll(enemyBuild);
    return calc.estimateDefendBattleResults(
            proData, zone, attackers, defenders, attack.getMaxBombardUnits())
        .getWinPercentage();
  }

  private int findSailingDistance(
      final Territory from,
      final Territory to,
      final Predicate<Territory> canSail,
      final List<Unit> ships) {
    return from.equals(to)
        ? 0
        : data.getMap()
            .getRouteForUnits(from, to, canSail, ships, player)
            .map(Route::numberOfSteps)
            .orElse(NO_ROUTE);
  }

  /**
   * {@code ships}, my other warships that can reach {@code zone}, and the planes at sea that fit on
   * their carriers there. A plane that can help hold a threatened capital stays behind.
   */
  private List<Unit> findFleetSailingTo(final Territory zone, final List<Unit> ships) {
    final Map<Territory, ProTerritory> moveMap =
        territoryManager.getDefendOptions().getTerritoryMap();
    final Territory capital = proData.getMyCapital();
    final ProTerritory capitalAttack = territoryManager.getEnemyAttackOptions().getMax(capital);
    final boolean isCapitalThreatened =
        capitalAttack != null && !capitalAttack.getMaxAmphibUnits().isEmpty();
    final List<Unit> fleet = new ArrayList<>(ships);
    final List<Unit> planes = new ArrayList<>();
    territoryManager
        .getDefendOptions()
        .getUnitMoveMap()
        .forEach(
            (unit, destinations) -> {
              if (!destinations.contains(zone) || !unit.isOwnedBy(player)) {
                return;
              }
              if (IS_WARSHIP.test(unit) && !fleet.contains(unit)) {
                fleet.add(unit);
              } else if (Matches.unitCanLandOnCarrier().test(unit)
                  && unitTerritoryMap.get(unit).isWater()
                  && !(isCapitalThreatened && destinations.contains(capital))) {
                planes.add(unit);
              }
            });
    final Set<Unit> aboard = new HashSet<>(fleet);
    aboard.addAll(moveMap.get(zone).getCantMoveUnits());
    fleet.forEach(ship -> aboard.addAll(findAlliedPlanesAboard(ship)));
    for (final Unit plane : planes) {
      if (ProTransportUtils.validateCarrierCapacity(player, zone, aboard, plane)) {
        aboard.add(plane);
        fleet.add(plane);
      }
    }
    return fleet;
  }

  /**
   * Sends carriers to where they catch the planes that the first plan left without a deck, before
   * anything else gives them another task. A zone for more of the planes comes first, then the one
   * where the enemy gains least.
   */
  private void sendCarriersToPlanes() {
    final ProMyMoveOptions options = territoryManager.getDefendOptions();
    final Map<Unit, Set<Territory>> moves = new HashMap<>(options.getUnitMoveMap());
    for (final ProTerritory patd : options.getTerritoryMap().values()) {
      final Territory zone = patd.getTerritory();
      if (zone.isWater()) {
        CollectionUtils.getMatches(
                patd.getCantMoveUnits(),
                unit -> unit.isOwnedBy(player) && zone.equals(unitTerritoryMap.get(unit)))
            .forEach(unit -> moves.put(unit, Set.of(zone)));
      }
    }
    final Set<Unit> planes = new HashSet<>(strandedPlanes);
    planes.retainAll(moves.keySet());
    while (!planes.isEmpty()) {
      final Optional<Catch> best =
          findCatches(planes, moves).stream()
              .max(
                  Comparator.<Catch>comparingInt(option -> countCaughtWith(option, planes, moves))
                      .thenComparing(Comparator.comparingDouble(Catch::enemyGain).reversed()));
      if (best.isEmpty()) {
        ProLogger.warn("No carrier can catch " + planes);
        return;
      }
      final ProTerritory fleet = best.get().zone();
      ProLogger.debug("Fleet catches planes: " + best.get());
      best.get().units().forEach(unit -> assignToFleet(unit, fleet.getTerritory()));
      fillDecksWithOtherPlanesThatFought(fleet);
      planes.removeAll(best.get().units());
      moves.keySet().removeAll(best.get().units());
    }
  }

  /** The {@code units} that meet in a zone, among them the {@code planes} that need a deck. */
  private record Catch(ProTerritory zone, List<Unit> planes, List<Unit> units, double enemyGain) {}

  private List<Catch> findCatches(
      final Collection<Unit> planes, final Map<Unit, Set<Territory>> moves) {
    final List<Catch> catches = new ArrayList<>();
    for (final ProTerritory patd : territoryManager.getDefendOptions().getTerritoryMap().values()) {
      final Territory zone = patd.getTerritory();
      final List<Unit> landing =
          CollectionUtils.getMatches(planes, plane -> moves.get(plane).contains(zone));
      List<Unit> units = ProFollowingCarriers.find(zone, landing, moves, proData);
      while (units.isEmpty() && !landing.isEmpty()) {
        landing.removeLast();
        units = ProFollowingCarriers.find(zone, landing, moves, proData);
      }
      if (!landing.isEmpty()) {
        units.addAll(landing);
        final Collection<Unit> defenders = patd.getAllDefenders();
        defenders.addAll(units);
        catches.add(new Catch(patd, landing, units, findEnemyGain(patd, defenders)));
      }
    }
    return catches;
  }

  /** How many of {@code planes} get a deck if {@code first} is done and then the largest other. */
  private int countCaughtWith(
      final Catch first, final Set<Unit> planes, final Map<Unit, Set<Territory>> moves) {
    final Set<Unit> othersToCatch = new HashSet<>(planes);
    othersToCatch.removeAll(first.units());
    if (othersToCatch.isEmpty()) {
      return first.planes().size();
    }
    final Map<Unit, Set<Territory>> movesLeft = new HashMap<>(moves);
    movesLeft.keySet().removeAll(first.units());
    return first.planes().size()
        + findCatches(othersToCatch, movesLeft).stream()
            .mapToInt(option -> option.planes().size())
            .max()
            .orElse(0);
  }

  private void fillDecksWithOtherPlanesThatFought(final ProTerritory fleet) {
    final double gainWithout = findEnemyGain(fleet, fleet.getAllDefenders());
    final List<Unit> boarded =
        boardWhileDeckSpaceLasts(
            fleet,
            CollectionUtils.getMatches(
                territoryManager.getDefendOptions().getUnitMoveMap().keySet(),
                Matches.unitIsAir().and(Matches.unitHasMoved())));
    final double gainWith = findEnemyGain(fleet, fleet.getAllDefenders());
    fleet.getTempUnits().removeAll(boarded);
    if (gainWith < gainWithout) {
      boarded.forEach(plane -> assignToFleet(plane, fleet.getTerritory()));
    }
  }

  private void assignToFleet(final Unit unit, final Territory zone) {
    final ProMyMoveOptions options = territoryManager.getDefendOptions();
    final ProTerritory destination = options.getTerritoryMap().get(zone);
    final Territory start = unitTerritoryMap.get(unit);
    options.getUnitMoveMap().remove(unit);
    options.getTransportMoveMap().remove(unit);
    options.getTransportList().removeIf(transport -> transport.getTransport().equals(unit));
    if (unit.isTransporting(start)) {
      final List<Unit> cargo = List.copyOf(unit.getTransporting(start));
      destination.addUnits(cargo);
      destination.putAmphibAttackMap(unit, cargo);
      cargo.forEach(options.getUnitMoveMap()::remove);
    } else {
      destination.addUnit(unit);
    }
    destination.addCantMoveUnits(findAlliedPlanesAboard(unit));
  }

  private Collection<Unit> findAlliedPlanesAboard(final Unit ship) {
    return MoveValidator.carrierMustMoveWith(unitTerritoryMap.get(ship), player)
        .getOrDefault(ship, List.of());
  }

  private void determineIfMoveTerritoriesCanBeHeld() {
    ProLogger.info("Find max enemy attackers and if territories can be held");

    Map<Territory, ProTerritory> moveMap = territoryManager.getDefendOptions().getTerritoryMap();
    final ProOtherMoveOptions enemyAttackOptions = territoryManager.getEnemyAttackOptions();

    // Determine which territories can possibly be held
    for (final Territory t : moveMap.keySet()) {
      final ProTerritory patd = moveMap.get(t);

      // Check if no enemy attackers
      final ProTerritory enemyAttackMax = enemyAttackOptions.getMax(t);
      if (enemyAttackMax == null) {
        ProLogger.debug("Territory=" + t.getName() + ", CanHold=true since has no enemy attackers");
        continue;
      }

      // Check if min defenders can hold it (not considering AA)
      final Set<Unit> enemyAttackingUnits = new HashSet<>(enemyAttackMax.getMaxUnits());
      enemyAttackingUnits.addAll(enemyAttackMax.getMaxAmphibUnits());
      patd.setMaxEnemyUnits(enemyAttackingUnits);
      patd.setMaxEnemyBombardUnits(enemyAttackMax.getMaxBombardUnits());
      final List<Unit> minDefendingUnitsAndNotAa = minDefendingUnits(patd);
      final ProBattleResult minResult =
          calc.calculateBattleResults(
              proData,
              t,
              enemyAttackingUnits,
              minDefendingUnitsAndNotAa,
              enemyAttackMax.getMaxBombardUnits());
      patd.setMinBattleResult(minResult);
      if (minResult.getTuvSwing() <= 0 && !minDefendingUnitsAndNotAa.isEmpty()) {
        ProLogger.debug(
            "Territory="
                + t.getName()
                + ", CanHold=true"
                + ", MinDefenders="
                + minDefendingUnitsAndNotAa.size()
                + ", EnemyAttackers="
                + enemyAttackingUnits.size()
                + ", win%="
                + minResult.getWinPercentage()
                + ", EnemyTUVSwing="
                + minResult.getTuvSwing()
                + ", hasLandUnitRemaining="
                + minResult.isHasLandUnitRemaining());
        continue;
      }

      // Check if max defenders can hold it (not considering AA)
      final Set<Unit> defendingUnits = new HashSet<>(patd.getMaxUnits());
      defendingUnits.addAll(patd.getMaxAmphibUnits());
      defendingUnits.addAll(patd.getCantMoveUnits());
      if (proData.isBeta() && t.isWater()) {
        defendingUnits.removeAll(
            ProTransportUtils.getAirThatCantLandOnCarrier(player, t, List.copyOf(defendingUnits)));
      }
      final List<Unit> defendingUnitsAndNotAa =
          CollectionUtils.getMatches(defendingUnits, Matches.unitIsAaForAnything().negate());
      final ProBattleResult result =
          calc.calculateBattleResults(
              proData,
              t,
              enemyAttackingUnits,
              defendingUnitsAndNotAa,
              enemyAttackOptions.getMax(t).getMaxBombardUnits());
      int isFactory = 0;
      if (ProMatches.territoryHasInfraFactoryAndIsLand().test(t)) {
        isFactory = 1;
      }
      int isMyCapital = 0;
      if (t.equals(proData.getMyCapital())) {
        isMyCapital = 1;
      }
      final List<Unit> extraUnits = new ArrayList<>(defendingUnitsAndNotAa);
      extraUnits.removeAll(minDefendingUnitsAndNotAa);
      final double extraUnitValue = TuvUtils.getTuv(extraUnits, proData.getUnitValueMap());
      final double holdValue = extraUnitValue / 8 * (1 + 0.5 * isFactory) * (1 + 2.0 * isMyCapital);
      if (minDefendingUnitsAndNotAa.size() != defendingUnitsAndNotAa.size()
          && (result.getTuvSwing() - holdValue) < minResult.getTuvSwing()) {
        ProLogger.debug(
            "Territory="
                + t.getName()
                + ", CanHold=true"
                + ", MaxDefenders="
                + defendingUnitsAndNotAa.size()
                + ", EnemyAttackers="
                + enemyAttackingUnits.size()
                + ", minTUVSwing="
                + minResult.getTuvSwing()
                + ", win%="
                + result.getWinPercentage()
                + ", EnemyTUVSwing="
                + result.getTuvSwing()
                + ", hasLandUnitRemaining="
                + result.isHasLandUnitRemaining()
                + ", holdValue="
                + holdValue);
        continue;
      }

      // Can't hold territory
      patd.setCanHold(false);
      ProLogger.debug(
          "Can't hold Territory="
              + t.getName()
              + ", MaxDefenders="
              + defendingUnitsAndNotAa.size()
              + ", EnemyAttackers="
              + enemyAttackingUnits.size()
              + ", minTUVSwing="
              + minResult.getTuvSwing()
              + ", win%="
              + result.getWinPercentage()
              + ", EnemyTUVSwing="
              + result.getTuvSwing()
              + ", hasLandUnitRemaining="
              + result.isHasLandUnitRemaining()
              + ", holdValue="
              + holdValue);
    }
  }

  private static List<Unit> minDefendingUnits(final ProTerritory patd) {
    return CollectionUtils.getMatches(
        patd.getCantMoveUnits(), Matches.unitIsAaForAnything().negate());
  }

  /**
   * The enemy's win percentage, or more than any for Hard Beta's capital: if that ends up short of
   * defenders, the other territory is given up altogether.
   */
  private double findDanger(final ProTerritory patd) {
    return proData.isBeta() && patd.getTerritory().equals(proData.getMyCapital())
        ? Double.MAX_VALUE
        : patd.getBattleResult().getWinPercentage();
  }

  /** Whether the units assigned so far leave a territory that is worth defending to be taken. */
  private boolean needsMoreDefenders(final ProTerritory patd) {
    final Territory t = patd.getTerritory();
    final ProBattleResult result = patd.getBattleResult();
    return (t.equals(proData.getMyCapital())
            && result.getWinPercentage() > (100 - proData.getWinPercentage()))
        || (hasOrGetsFactory(patd)
            && result.getWinPercentage() > (100 - proData.getMinWinPercentage()))
        || result.getTuvSwing() >= 0
        || fallsToCombinedAttack(patd, patd.getEligibleDefenders(player));
  }

  /**
   * Whether, in Hard Beta, {@code defenders} leave my capital to a combined attack of several enemy
   * armies that are each too weak alone, though every unit that can reach it would hold it. A
   * capital that falls whatever I send is lost either way, so claiming units for it would only hold
   * back the other moves. Factories are not claimed here: a factory's value is small beside the
   * territories whose defence it would block, and in replays it blocked eight or more per turn.
   */
  private boolean fallsToCombinedAttack(final ProTerritory patd, final Collection<Unit> defenders) {
    final Territory t = patd.getTerritory();
    return proData.isBeta()
        && !t.isWater()
        && t.equals(proData.getMyCapital())
        && needsDefenceAgainstChain(t, defenders)
        && !needsDefenceAgainstChain(t, patd.getMaxDefenders());
  }

  private boolean needsDefenceAgainstChain(final Territory t, final Collection<Unit> defenders) {
    return ProCaptureChainUtils.needsDefence(
        proData,
        t,
        chains.runAndLog(proData, calc, territoryManager.getEnemyAttackOptions(), t, defenders));
  }

  /** Whether a factory stands in {@code patd}, or Hard Beta bought one to place there. */
  private boolean hasOrGetsFactory(final ProTerritory patd) {
    return ProMatches.territoryHasInfraFactoryAndIsLand().test(patd.getTerritory())
        || (proData.isBeta()
            && patd.getCantMoveUnits().stream().anyMatch(Matches.unitCanProduceUnits()));
  }

  private List<ProTerritory> prioritizeDefendOptions(
      final Map<Territory, ProTerritory> factoryMoveMap) {

    ProLogger.info("Prioritizing territories to try to defend");

    Map<Territory, ProTerritory> moveMap = territoryManager.getDefendOptions().getTerritoryMap();
    final ProOtherMoveOptions enemyAttackOptions = territoryManager.getEnemyAttackOptions();

    // Calculate value of defending territory
    for (final Territory t : moveMap.keySet()) {
      // Determine if it is my capital or adjacent to my capital
      final int isMyCapital = t.equals(proData.getMyCapital()) ? 1 : 0;

      // Determine if it has a factory
      int isFactory = 0;
      if (ProMatches.territoryHasInfraFactoryAndIsLand().test(t)
          || (factoryMoveMap != null && factoryMoveMap.containsKey(t))) {
        isFactory = 1;
      }

      // Determine production value
      final int production =
          (t.equals(proData.getMyCapital()) ? 0 : TerritoryAttachment.getProduction(t))
              + (int) Math.round(ProNationalObjectiveUtils.value(proData, player, t));
      final int isCapital = ProCombatMoveAi.isCapitalWorthDefending(t, player, data) ? 1 : 0;

      // Determine neighbor value
      double neighborValue = 0;
      if (!t.isWater()) {
        final Set<Territory> landNeighbors =
            data.getMap().getNeighbors(t, Matches.territoryIsLand());
        for (final Territory neighbor : landNeighbors) {
          double neighborProduction = TerritoryAttachment.getProduction(neighbor);
          if (Matches.isTerritoryAllied(player).test(neighbor)) {
            neighborProduction *= 0.1;
          }
          neighborValue += neighborProduction;
        }
      }

      // Determine defending unit value
      final ProTerritory proTerritory = moveMap.get(t);
      final int cantMoveUnitValue =
          TuvUtils.getTuv(proTerritory.getCantMoveUnits(), proData.getUnitValueMap());
      double unitOwnerMultiplier = 1;
      if (proTerritory.getCantMoveUnits().stream().noneMatch(Matches.unitIsOwnedBy(player))) {
        if (t.isWater()
            && proTerritory.getCantMoveUnits().stream()
                .noneMatch(Matches.unitIsSeaTransportButNotCombatSeaTransport())) {
          unitOwnerMultiplier = 0;
        } else {
          unitOwnerMultiplier = 0.5;
        }
      }

      // Calculate defense value for prioritization
      final double territoryValue =
          unitOwnerMultiplier
              * (2.0 * production
                  + 10.0 * isFactory
                  + 0.5 * cantMoveUnitValue
                  + 0.5 * neighborValue)
              * (1 + 10.0 * isMyCapital)
              * (1 + 4.0 * isCapital);
      proTerritory.setValue(territoryValue);
    }

    // Sort attack territories by value
    final List<ProTerritory> prioritizedTerritories = new ArrayList<>(moveMap.values());
    prioritizedTerritories.sort(Comparator.comparingDouble(ProTerritory::getValue).reversed());

    // Remove territories that I'm not going to try to defend
    for (final Iterator<ProTerritory> it = prioritizedTerritories.iterator(); it.hasNext(); ) {
      final ProTerritory patd = it.next();
      final Territory t = patd.getTerritory();
      final boolean hasFactory = hasOrGetsFactory(patd);
      final ProBattleResult minResult = patd.getMinBattleResult();
      final int cantMoveUnitValue =
          TuvUtils.getTuv(patd.getCantMoveUnits(), proData.getUnitValueMap());
      final List<Unit> maxEnemyUnits = patd.getMaxEnemyUnits();
      final boolean isLandAndCanOnlyBeAttackedByAir =
          !t.isWater()
              && !maxEnemyUnits.isEmpty()
              && maxEnemyUnits.stream().allMatch(Matches.unitIsAir());
      final boolean isNotFactoryAndShouldHold =
          !hasFactory && (minResult.getTuvSwing() <= 0 || !minResult.isHasLandUnitRemaining());
      final boolean canAlreadyBeHeld =
          minResult.getTuvSwing() <= 0
              && minResult.getWinPercentage() < (100 - proData.getWinPercentage());
      final boolean isNotFactoryAndHasNoEnemyNeighbors =
          !t.isWater()
              && !hasFactory
              // Planes that can only land here can be lost to a landing
              && !(proData.isBeta() && patd.getUnits().stream().anyMatch(Matches.unitIsAir()))
              && !ProMatches.territoryHasNeighborOwnedByAndHasLandUnit(
                      data.getMap(), ProUtils.getPotentialEnemyPlayers(player))
                  .test(t);
      final boolean isNotFactoryAndOnlyAmphib =
          !t.isWater()
              && !hasFactory
              && patd.getMaxUnits().stream().noneMatch(Matches.unitIsLand())
              && cantMoveUnitValue < 5;
      // The single strongest army doesn't take it, but Hard Beta also counts the armies that follow
      // each other
      final boolean heldOnlyAgainstOneArmy =
          patd.isCanHold()
              && (isNotFactoryAndShouldHold || canAlreadyBeHeld)
              && fallsToCombinedAttack(patd, minDefendingUnits(patd));
      if (!patd.isCanHold()
          || patd.getValue() <= 0
          || isLandAndCanOnlyBeAttackedByAir
          || (isNotFactoryAndShouldHold && !heldOnlyAgainstOneArmy)
          || (canAlreadyBeHeld && !heldOnlyAgainstOneArmy)
          || isNotFactoryAndHasNoEnemyNeighbors
          || isNotFactoryAndOnlyAmphib) {
        final double tuvSwing = minResult.getTuvSwing();
        final boolean hasRemainingLandUnit = minResult.isHasLandUnitRemaining();
        ProLogger.debug(
            "Removing territory="
                + t.getName()
                + ", value="
                + patd.getValue()
                + ", CanHold="
                + patd.isCanHold()
                + ", isLandAndCanOnlyBeAttackedByAir="
                + isLandAndCanOnlyBeAttackedByAir
                + ", isNotFactoryAndShouldHold="
                + isNotFactoryAndShouldHold
                + ", canAlreadyBeHeld="
                + canAlreadyBeHeld
                + ", isNotFactoryAndHasNoEnemyNeighbors="
                + isNotFactoryAndHasNoEnemyNeighbors
                + ", isNotFactoryAndOnlyAmphib="
                + isNotFactoryAndOnlyAmphib
                + ", tuvSwing="
                + tuvSwing
                + ", hasRemainingLandUnit="
                + hasRemainingLandUnit
                + ", maxEnemyUnits="
                + patd.getMaxEnemyUnits().size());
        it.remove();
      }
    }

    // Add best sea production territory for sea factories
    List<Territory> seaFactories =
        CollectionUtils.getMatches(
            data.getMap().getTerritories(),
            ProMatches.territoryHasFactoryAndIsNotConqueredOwnedLand(player));
    seaFactories =
        CollectionUtils.getMatches(
            seaFactories, ProMatches.territoryHasInfraFactoryAndIsOwnedLandAdjacentToSea(player));
    final Predicate<Territory> canMoveSeaUnits = ProMatches.territoryCanMoveSeaUnits(player, true);
    final Set<Territory> territoriesToCheck = new HashSet<>(seaFactories);
    for (final Territory t : seaFactories) {
      territoriesToCheck.addAll(data.getMap().getNeighbors(t, canMoveSeaUnits));
    }
    final Map<Territory, Double> territoryValueMap =
        ProTerritoryValueUtils.findTerritoryValues(
            proData,
            player,
            territoryManager.getCantHoldTerritories(),
            List.of(),
            territoriesToCheck);
    for (final Territory t : seaFactories) {
      if (territoryValueMap.get(t) >= 1) {
        continue;
      }
      final Set<Territory> neighbors = data.getMap().getNeighbors(t, canMoveSeaUnits);
      double maxValue = 0;
      Territory maxTerritory = null;
      for (final Territory neighbor : neighbors) {
        if (canHold(moveMap, neighbor) && territoryValueMap.get(neighbor) > maxValue) {
          maxTerritory = neighbor;
          maxValue = territoryValueMap.get(neighbor);
        }
      }
      // Enemy air alone can't stay in the sea zone to block placing ships there
      if (maxTerritory != null
          && enemyAttackOptions.getMax(maxTerritory) != null
          && !(proData.isBeta()
              && moveMap.get(maxTerritory).getMaxEnemyUnits().stream()
                  .allMatch(Matches.unitIsAir()))
          && !prioritizedTerritories.contains(moveMap.get(maxTerritory))) {
        prioritizedTerritories.add(moveMap.get(maxTerritory));
      }
    }

    // Log prioritized territories
    for (final ProTerritory attackTerritoryData : prioritizedTerritories) {
      ProLogger.debug(
          "Value="
              + attackTerritoryData.getValue()
              + ", "
              + attackTerritoryData.getTerritory().getName());
    }
    return prioritizedTerritories;
  }

  private void moveUnitsToDefendTerritories(
      final boolean isCombatMove,
      final List<ProTerritory> prioritizedTerritories,
      final int enemyDistance) {
    ProLogger.info("Determine units to defend territories with");
    if (prioritizedTerritories.isEmpty()) {
      return;
    }

    final Map<Territory, ProTerritory> moveMap =
        territoryManager.getDefendOptions().getTerritoryMap();
    final Map<Unit, Set<Territory>> unitMoveMap =
        territoryManager.getDefendOptions().getUnitMoveMap();
    final Map<Unit, Set<Territory>> transportMoveMap =
        territoryManager.getDefendOptions().getTransportMoveMap();
    final List<ProTransport> transportMapList =
        territoryManager.getDefendOptions().getTransportList();

    // Assign units to territories by prioritization
    int numToDefend = 1;
    while (true) {

      // Reset lists
      for (final ProTerritory t : moveMap.values()) {
        t.getTempUnits().clear();
        t.getTempAmphibAttackMap().clear();
        t.getTransportTerritoryMap().clear();
        t.setBattleResult(null);
      }

      // Determine number of territories to defend
      if (numToDefend <= 0) {
        break;
      }
      final List<ProTerritory> territoriesToTryToDefend =
          prioritizedTerritories.subList(0, numToDefend);

      // Loop through all units and determine defend options
      final Map<Unit, Set<Territory>> unitDefendOptions = new HashMap<>();
      for (final Unit unit : unitMoveMap.keySet()) {
        // Find number of move options
        final Set<Territory> canDefendTerritories = new LinkedHashSet<>();
        for (final ProTerritory attackTerritoryData : territoriesToTryToDefend) {
          if (unitMoveMap.get(unit).contains(attackTerritoryData.getTerritory())) {
            canDefendTerritories.add(attackTerritoryData.getTerritory());
          }
        }
        unitDefendOptions.put(unit, canDefendTerritories);
      }

      // Sort units by number of defend options and cost
      final Map<Unit, Set<Territory>> sortedUnitMoveOptions =
          ProSortMoveOptionsUtils.sortUnitMoveOptions(proData, unitDefendOptions);
      final List<Unit> addedUnits = new ArrayList<>();

      // Set enough units in territories to have at least a chance of winning
      for (final Unit unit : sortedUnitMoveOptions.keySet()) {
        final boolean isAirUnit = unit.getUnitAttachment().isAir();
        if (isAirUnit || Matches.unitIsCarrier().test(unit) || addedUnits.contains(unit)) {
          continue; // skip air and carrier units
        }
        final TreeMap<Double, Territory> estimatesMap = new TreeMap<>();
        for (final Territory t : sortedUnitMoveOptions.get(unit)) {
          final ProTerritory proTerritory = moveMap.get(t);
          final double estimate =
              ProBattleUtils.estimateStrengthDifference(
                  t, proTerritory.getMaxEnemyUnits(), proTerritory.getEligibleDefenders(player));
          estimatesMap.put(estimate, t);
        }
        if (!estimatesMap.isEmpty() && estimatesMap.lastKey() > 60) {
          final Territory minWinTerritory = estimatesMap.lastEntry().getValue();
          final List<Unit> unitsToAdd = ProTransportUtils.getUnitsToAdd(proData, unit, moveMap);
          moveMap.get(minWinTerritory).addTempUnits(unitsToAdd);
          addedUnits.addAll(unitsToAdd);
        }
      }
      sortedUnitMoveOptions.keySet().removeAll(addedUnits);

      // Set non-air units in territories
      for (final Unit unit : sortedUnitMoveOptions.keySet()) {
        if (Matches.unitCanLandOnCarrier().test(unit) || addedUnits.contains(unit)) {
          continue;
        }
        Territory maxWinTerritory = null;
        double maxWinPercentage = -1;
        for (final Territory t : sortedUnitMoveOptions.get(unit)) {
          final ProTerritory proTerritory = moveMap.get(t);
          proTerritory.setBattleResultIfNull(
              () ->
                  calc.estimateDefendBattleResults(
                      proData, proTerritory, proTerritory.getEligibleDefenders(player)));
          final double danger = findDanger(proTerritory);
          if (danger > maxWinPercentage && needsMoreDefenders(proTerritory)) {
            maxWinTerritory = t;
            maxWinPercentage = danger;
          }
        }
        if (maxWinTerritory != null) {
          ProTerritory to = moveMap.get(maxWinTerritory);
          to.setBattleResult(null);
          final List<Unit> unitsToAdd = ProTransportUtils.getUnitsToAdd(proData, unit, moveMap);
          to.addTempUnits(unitsToAdd);
          addedUnits.addAll(unitsToAdd);
          moveAlliedCarriedFighters(unit, to);
        }
      }
      sortedUnitMoveOptions.keySet().removeAll(addedUnits);

      // Set air units in territories
      for (final Unit unit : sortedUnitMoveOptions.keySet()) {
        Territory maxWinTerritory = null;
        double maxWinPercentage = -1;
        for (final Territory t : sortedUnitMoveOptions.get(unit)) {
          final ProTerritory proTerritory = moveMap.get(t);
          if (t.isWater()
              && Matches.unitIsAir().test(unit)
              && !ProTransportUtils.validateCarrierCapacity(
                  player, t, proTerritory.getAllDefendersForCarrierCalcs(data, player), unit)) {
            continue; // skip moving air to water if not enough carrier capacity
          }
          if (!t.isWater()
              && !t.isOwnedBy(player)
              && Matches.unitIsAir().test(unit)
              && !ProMatches.territoryHasInfraFactoryAndIsLand().test(t)) {
            continue; // skip moving air units to allied land without a factory
          }
          proTerritory.setBattleResultIfNull(
              () ->
                  calc.estimateDefendBattleResults(
                      proData, proTerritory, proTerritory.getEligibleDefenders(player)));
          final double danger = findDanger(proTerritory);
          if (danger > maxWinPercentage && needsMoreDefenders(proTerritory)) {
            maxWinTerritory = t;
            maxWinPercentage = danger;
          }
        }
        if (maxWinTerritory != null) {
          moveMap.get(maxWinTerritory).addTempUnit(unit);
          moveMap.get(maxWinTerritory).setBattleResult(null);
          addedUnits.add(unit);
        }
      }
      sortedUnitMoveOptions.keySet().removeAll(addedUnits);

      // Loop through all my transports and see which territories they can defend from current list
      final List<Unit> alreadyMovedTransports = new ArrayList<>();
      if (!Properties.getTransportCasualtiesRestricted(data.getProperties())) {
        final Map<Unit, Set<Territory>> transportDefendOptions = new HashMap<>();
        for (final Unit unit : transportMoveMap.keySet()) {
          // Find number of defend options
          final Set<Territory> canDefendTerritories = new HashSet<>();
          for (final ProTerritory attackTerritoryData : territoriesToTryToDefend) {
            if (transportMoveMap.get(unit).contains(attackTerritoryData.getTerritory())) {
              canDefendTerritories.add(attackTerritoryData.getTerritory());
            }
          }
          if (!canDefendTerritories.isEmpty()) {
            transportDefendOptions.put(unit, canDefendTerritories);
          }
        }

        // Loop through transports with move options and determine if any naval defense needs it
        for (final Unit transport : transportDefendOptions.keySet()) {
          // Find current naval defense that needs transport if it isn't transporting units
          for (final Territory t : transportDefendOptions.get(transport)) {
            if (!transport.isTransporting(proData.getUnitTerritory(transport))) {
              final ProTerritory proTerritory = moveMap.get(t);
              proTerritory.setBattleResultIfNull(
                  () ->
                      calc.estimateDefendBattleResults(
                          proData, proTerritory, proTerritory.getAllDefenders()));
              final ProBattleResult result = proTerritory.getBattleResult();
              if (result.getTuvSwing() > 0) {
                proTerritory.addTempUnit(transport);
                proTerritory.setBattleResult(null);
                alreadyMovedTransports.add(transport);
                ProLogger.trace("Adding defend transport to: " + t.getName());
                break;
              }
            }
          }
        }
      }

      // Loop through all my transports and see which can make amphib move
      final Map<Unit, Set<Territory>> amphibMoveOptions = new HashMap<>();
      for (final ProTransport proTransportData : transportMapList) {
        // If already used to defend then ignore
        if (alreadyMovedTransports.contains(proTransportData.getTransport())) {
          continue;
        }

        // Find number of amphib move options
        final Set<Territory> canAmphibMoveTerritories = new HashSet<>();
        for (final ProTerritory attackTerritoryData : territoriesToTryToDefend) {
          if (proTransportData.getTransportMap().containsKey(attackTerritoryData.getTerritory())) {
            canAmphibMoveTerritories.add(attackTerritoryData.getTerritory());
          }
        }
        if (!canAmphibMoveTerritories.isEmpty()) {
          amphibMoveOptions.put(proTransportData.getTransport(), canAmphibMoveTerritories);
        }
      }

      // Loop through transports with amphib move options and determine if any land defense needs it
      for (final Unit transport : amphibMoveOptions.keySet()) {
        // Find current land defense results for territories that unit can amphib move
        for (final Territory t : amphibMoveOptions.get(transport)) {
          final ProTerritory proTerritory = moveMap.get(t);
          proTerritory.setBattleResultIfNull(
              () ->
                  calc.estimateDefendBattleResults(
                      proData, proTerritory, proTerritory.getAllDefenders()));

          final ProBattleResult result = proTerritory.getBattleResult();
          final boolean hasFactory = hasOrGetsFactory(proTerritory);
          if ((t.equals(proData.getMyCapital())
                  && result.getWinPercentage() > (100 - proData.getWinPercentage()))
              || (hasFactory && result.getWinPercentage() > (100 - proData.getMinWinPercentage()))
              || result.getTuvSwing() > 0) {

            // Get all units that have already moved
            final List<Unit> alreadyMovedUnits = new ArrayList<>();
            for (final ProTerritory t2 : moveMap.values()) {
              alreadyMovedUnits.addAll(t2.getUnits());
              alreadyMovedUnits.addAll(t2.getTempUnits());
            }

            // Find units that haven't moved and can be transported
            boolean addedAmphibUnits = false;
            for (final ProTransport proTransportData : transportMapList) {
              if (proTransportData.getTransport().equals(transport)) {

                // Find units to transport
                final Set<Territory> territoriesCanLoadFrom =
                    proTransportData.getTransportMap().get(t);
                final List<Unit> amphibUnitsToAdd =
                    ProTransportUtils.getUnitsToTransportFromTerritories(
                        player, transport, territoriesCanLoadFrom, alreadyMovedUnits);
                if (amphibUnitsToAdd.isEmpty()) {
                  continue;
                }

                // Find safest territory to unload from
                final Set<Territory> territoriesToMoveTransport =
                    data.getMap()
                        .getNeighbors(t, ProMatches.territoryCanMoveSeaUnits(player, isCombatMove));
                final Set<Territory> loadFromTerritories = new HashSet<>();
                for (final Unit u : amphibUnitsToAdd) {
                  loadFromTerritories.add(unitTerritoryMap.get(u));
                }
                final Territory minTerritory =
                    ProScoring.lowestScoring(
                            territoriesToMoveTransport,
                            territoryToMoveTransport -> {
                              final ProTerritory proDestination =
                                  moveMap.get(territoryToMoveTransport);
                              if (!proTransportData
                                      .getSeaTransportMap()
                                      .containsKey(territoryToMoveTransport)
                                  || !proTransportData
                                      .getSeaTransportMap()
                                      .get(territoryToMoveTransport)
                                      .containsAll(loadFromTerritories)
                                  || proDestination == null
                                  || !(proDestination.isCanHold() || hasFactory)) {
                                return Double.POSITIVE_INFINITY;
                              }
                              final List<Unit> attackers = proDestination.getMaxEnemyUnits();
                              final Collection<Unit> defenders = proDestination.getAllDefenders();
                              defenders.add(transport);
                              return ProBattleUtils.estimateStrengthDifference(
                                  territoryToMoveTransport, attackers, defenders);
                            })
                        .map(ProScoring.Scored::item)
                        .orElse(null);
                if (minTerritory != null) {
                  // Add amphib defense
                  proTerritory.getTransportTerritoryMap().put(transport, minTerritory);
                  proTerritory.addTempUnits(amphibUnitsToAdd);
                  proTerritory.putTempAmphibAttackMap(transport, amphibUnitsToAdd);
                  proTerritory.setBattleResult(null);
                  for (final Unit unit : amphibUnitsToAdd) {
                    sortedUnitMoveOptions.remove(unit);
                  }
                  ProLogger.trace(
                      "Adding amphibious defense to: "
                          + t
                          + ", units="
                          + amphibUnitsToAdd
                          + ", unloadTerritory="
                          + minTerritory);
                  addedAmphibUnits = true;
                  break;
                }
              }
            }
            if (addedAmphibUnits) {
              break;
            }
          }
        }
      }

      // Determine if all defenses are successful
      boolean areSuccessful = true;
      boolean containsCapital = false;
      final Set<Territory> territoriesToCheck = new HashSet<>();
      for (final ProTerritory patd : territoriesToTryToDefend) {
        final Territory t = patd.getTerritory();
        territoriesToCheck.add(t);
        final List<Unit> nonAirDefenders =
            CollectionUtils.getMatches(patd.getTempUnits(), Matches.unitIsNotAir());
        for (final Unit u : nonAirDefenders) {
          territoriesToCheck.add(unitTerritoryMap.get(u));
        }
      }
      final Map<Territory, Double> territoryValueMap =
          ProTerritoryValueUtils.findTerritoryValues(
              proData,
              player,
              territoryManager.getCantHoldTerritories(),
              List.of(),
              territoriesToCheck);
      ProLogger.debug("Current number of territories: " + numToDefend);
      for (final ProTerritory patd : territoriesToTryToDefend) {
        final Territory t = patd.getTerritory();
        if (proData.isBeta()) {
          releasePlanesThatDontHold(patd);
        }

        // Find defense result and hold value based on used defenders TUV
        final ProBattleResult result = calc.calculateBattleResults(proData, patd);
        patd.setBattleResult(result);
        int isFactory = 0;
        if (hasOrGetsFactory(patd)) {
          isFactory = 1;
        }
        int isMyCapital = 0;
        if (t.equals(proData.getMyCapital())) {
          isMyCapital = 1;
          containsCapital = true;
        }
        final double extraUnitValue =
            TuvUtils.getTuv(patd.getTempUnits(), proData.getUnitValueMap());
        final List<Unit> unsafeTransports = new ArrayList<>();
        for (final Unit transport : patd.getTransportTerritoryMap().keySet()) {
          final Territory transportTerritory = patd.getTransportTerritoryMap().get(transport);
          if (!moveMap.get(transportTerritory).isCanHold()) {
            unsafeTransports.add(transport);
          }
        }
        final int unsafeTransportValue =
            TuvUtils.getTuv(unsafeTransports, proData.getUnitValueMap());
        final double holdValue =
            extraUnitValue / 8 * (1 + 0.5 * isFactory) * (1 + 2.0 * isMyCapital)
                - unsafeTransportValue;

        // Find strategic value
        boolean hasHigherStrategicValue = true;
        if (!t.isWater() && !t.equals(proData.getMyCapital()) && !hasOrGetsFactory(patd)) {
          double totalValue = 0.0;
          final List<Unit> nonAirDefenders =
              CollectionUtils.getMatches(patd.getTempUnits(), Matches.unitIsNotAir());
          for (final Unit u : nonAirDefenders) {
            totalValue += territoryValueMap.get(unitTerritoryMap.get(u));
          }
          final double averageValue = totalValue / nonAirDefenders.size();
          if (territoryValueMap.get(t) < averageValue) {
            hasHigherStrategicValue = false;
            ProLogger.trace(
                t
                    + " has lower value then move from with value="
                    + territoryValueMap.get(t)
                    + ", averageMoveFromValue="
                    + averageValue);
          }
        }

        // Check if its worth defending
        if (isLostForMore(patd, result, patd.getMinBattleResult())
            || (result.getTuvSwing() - holdValue)
                > Math.max(0, patd.getMinBattleResult().getTuvSwing())
            || (!hasHigherStrategicValue
                && (result.getTuvSwing() + extraUnitValue / 2)
                    >= patd.getMinBattleResult().getTuvSwing())) {
          areSuccessful = false;
        }
        ProLogger.debug(
            patd.getResultString()
                + ", holdValue="
                + holdValue
                + ", minTUVSwing="
                + patd.getMinBattleResult().getTuvSwing()
                + ", hasHighStrategicValue="
                + hasHigherStrategicValue
                + ", defenders="
                + patd.getAllDefenders()
                + ", attackers="
                + patd.getMaxEnemyUnits());
      }

      final Territory currentTerritory = prioritizedTerritories.get(numToDefend - 1).getTerritory();
      if (areSuccessful) {
        // Check that the defenders sent here don't leave my capital to combined attacks
        final Collection<Unit> sentDefenders = moveMap.get(currentTerritory).getAllDefenders();
        for (final ProTerritory patd : territoriesToTryToDefend) {
          if (!patd.getTerritory().equals(currentTerritory)
              && !Collections.disjoint(sentDefenders, patd.getMaxDefenders())
              && fallsToCombinedAttack(patd, patd.getEligibleDefenders(player))) {
            areSuccessful = false;
            ProLogger.debug(
                patd.getTerritory() + " isn't safe from combined attacks after defense moves");
            break;
          }
        }
      }

      final Territory myCapital = proData.getMyCapital();
      if (myCapital != null) {
        // Check capital defense
        if (containsCapital
            && !currentTerritory.equals(myCapital)
            && moveMap.get(myCapital).getBattleResult().getWinPercentage()
                > (100 - proData.getWinPercentage())
            && !Collections.disjoint(
                moveMap.get(currentTerritory).getAllDefenders(),
                moveMap.get(myCapital).getMaxDefenders())) {
          areSuccessful = false;
          ProLogger.debug(
              "Capital isn't safe after defense moves with winPercentage="
                  + moveMap.get(myCapital).getBattleResult().getWinPercentage());
        }

        // Check capital local superiority
        if (!currentTerritory.isWater() && enemyDistance >= 2 && enemyDistance <= 3) {
          final int distance =
              data.getMap()
                  .getDistance(
                      myCapital,
                      currentTerritory,
                      ProMatches.territoryCanMoveLandUnits(player, true));
          if (distance > 0
              && (enemyDistance == distance || enemyDistance == (distance - 1))
              && !ProBattleUtils.territoryHasLocalLandSuperiorityAfterMoves(
                  proData, myCapital, enemyDistance, player, moveMap)) {
            areSuccessful = false;
            ProLogger.debug(
                "Capital doesn't have local land superiority after defense "
                    + "moves with enemyDistance="
                    + enemyDistance);
          }
        }
      }

      // Determine whether to try more territories, remove a territory, or end
      if (areSuccessful) {
        numToDefend++;
        for (final ProTerritory patd : territoriesToTryToDefend) {
          patd.setCanAttack(true);
        }

        // Can defend all territories in list so end
        if (numToDefend > prioritizedTerritories.size()) {
          break;
        }
      } else {

        // Remove territory last territory in prioritized list since we can't hold them all
        ProLogger.debug("Removing territory: " + currentTerritory);
        prioritizedTerritories.get(numToDefend - 1).setCanHold(false);
        prioritizedTerritories.remove(numToDefend - 1);
        if (numToDefend > prioritizedTerritories.size()) {
          numToDefend--;
        }
      }
    }

    commitTempMoves();
    ProLogger.debug("Final number of territories: " + (numToDefend - 1));
  }

  /**
   * Takes back the planes sent to defend land that falls even with them, unless they cost the enemy
   * more than it gains from them or it is a capital. They find a safer place later.
   */
  private void releasePlanesThatDontHold(final ProTerritory patd) {
    final Territory t = patd.getTerritory();
    final List<Unit> planes = CollectionUtils.getMatches(patd.getTempUnits(), Matches.unitIsAir());
    if (planes.isEmpty()
        || t.isWater()
        || t.equals(proData.getMyCapital())
        || ProUtils.getLiveAlliedCapitals(data, player).contains(t)) {
      return;
    }
    final ProBattleResult with = calc.calculateBattleResults(proData, patd);
    if (with.getWinPercentage() < proData.getMinWinPercentage()) {
      return;
    }
    final Collection<Unit> others = patd.getAllDefenders();
    others.removeAll(planes);
    if (with.getTuvSwing() > calc.calculateBattleResults(proData, patd, others).getTuvSwing()) {
      ProLogger.debug(t + " falls even with planes, so these don't defend it: " + planes);
      patd.getTempUnits().removeAll(planes);
      patd.setBattleResult(null);
    }
  }

  /**
   * Whether, in Hard Beta, a territory falls even with the defenders of {@code result}, and the
   * enemy gains more from them than from the fewer ones of {@code resultWithFewer}. Capitals are
   * defended either way, and a factory until it is nearly sure to fall.
   */
  private boolean isLostForMore(
      final ProTerritory patd,
      final ProBattleResult result,
      final ProBattleResult resultWithFewer) {
    final Territory t = patd.getTerritory();
    final double lostPercentage =
        hasOrGetsFactory(patd) ? proData.getWinPercentage() : proData.getMinWinPercentage();
    return proData.isBeta()
        && !t.equals(proData.getMyCapital())
        && !ProUtils.getLiveAlliedCapitals(data, player).contains(t)
        && result.getWinPercentage() >= lostPercentage
        && result.getTuvSwing() > Math.max(0, resultWithFewer.getTuvSwing());
  }

  /**
   * Takes the units in {@code landOptions} back from land that falls even with them when they can
   * go to land that holds, except a few cheap guards. Returns whether it took any, which then have
   * to move again.
   */
  private boolean leaveLostLand(final Map<Unit, Set<Territory>> landOptions) {
    boolean tookAny = false;
    final Map<Territory, ProTerritory> moveMap =
        territoryManager.getDefendOptions().getTerritoryMap();
    for (final ProTerritory patd : moveMap.values()) {
      final Territory t = patd.getTerritory();
      if (t.isWater() || patd.getMaxEnemyUnits().isEmpty()) {
        continue;
      }
      final List<Unit> extra =
          CollectionUtils.getMatches(
              patd.getUnits(),
              u ->
                  landOptions.getOrDefault(u, Set.of()).stream()
                      .anyMatch(other -> !other.equals(t) && canHold(moveMap, other)));
      final Collection<Unit> fewer = patd.getAllDefenders();
      fewer.removeAll(extra);
      final int guards =
          CollectionUtils.countMatches(fewer, ProMatches.unitIsAlliedLandAndNotInfra(player));
      final int maxGuardValue = TerritoryAttachment.getProduction(t) + 3;
      final List<Unit> addedGuards =
          extra.stream()
              .filter(u -> landOptions.get(u).contains(t))
              .filter(u -> proData.getUnitValue(u.getType()) <= maxGuardValue)
              .sorted(Comparator.comparingInt(u -> proData.getUnitValue(u.getType())))
              .limit(Math.max(0, MAX_GUARDS_OF_LOST_LAND - guards))
              .toList();
      extra.removeAll(addedGuards);
      fewer.addAll(addedGuards);
      if (!extra.isEmpty()
          && isLostForMore(
              patd,
              calc.calculateBattleResults(proData, patd),
              calc.calculateBattleResults(proData, patd, fewer))) {
        ProLogger.debug(t + " falls even with these, so they leave: " + summarizeUnits(extra));
        patd.getUnits().removeAll(extra);
        patd.setCanHold(false);
        patd.setBattleResult(null);
        extra.forEach(
            u -> territoryManager.getDefendOptions().getUnitMoveMap().put(u, landOptions.get(u)));
        tookAny = true;
      }
    }
    return tookAny;
  }

  /**
   * Fills the free decks of a fleet with idle planes, and with planes sent to defend land other
   * than factories and my capital if that costs the enemy more at sea than it gains there. The
   * planes stay in the units of that land until the fleet's move is final. Returns the planes
   * taken.
   */
  private List<Unit> boardPlanes(
      final ProTerritory fleet, final Set<Unit> idleUnits, final Set<Unit> planesAboard) {
    final List<Unit> boarded =
        boardWhileDeckSpaceLasts(
            fleet, CollectionUtils.getMatches(idleUnits, u -> !planesAboard.contains(u)));
    planesAboard.addAll(boarded);
    final double enemyGainAtSea = findEnemySwing(fleet, fleet.getAllDefenders());

    final Map<ProTerritory, Double> tuvSwings = new HashMap<>();
    for (final ProTerritory land : territoryManager.getDefendOptions().getTerritoryMap().values()) {
      if (!land.getTerritory().isWater()
          && !land.getTerritory().equals(proData.getMyCapital())
          && !hasOrGetsFactory(land)
          && land.getUnits().stream().anyMatch(fleet.getMaxUnits()::contains)) {
        tuvSwings.put(land, calc.calculateBattleResults(proData, land).getTuvSwing());
      }
    }
    final List<ProTerritory> bestDefendedFirst =
        tuvSwings.keySet().stream().sorted(Comparator.comparingDouble(tuvSwings::get)).toList();
    final List<Unit> borrowed = new ArrayList<>();
    double enemyGainOnLand = 0;
    for (final ProTerritory land : bestDefendedFirst) {
      final Collection<Unit> defenders = land.getAllDefenders();
      defenders.removeAll(planesAboard);
      final double gainBefore = findEnemySwing(land, defenders);
      final List<Unit> planes =
          boardWhileDeckSpaceLasts(
              fleet, CollectionUtils.getMatches(land.getUnits(), defenders::contains));
      defenders.removeAll(planes);
      enemyGainOnLand +=
          Math.min(
                  findEnemySwing(land, defenders),
                  findEnemySwing(
                      land, CollectionUtils.getMatches(defenders, Matches.unitIsNotAir())))
              - gainBefore;
      borrowed.addAll(planes);
    }
    if (enemyGainAtSea - findEnemySwing(fleet, fleet.getAllDefenders()) > enemyGainOnLand) {
      planesAboard.addAll(borrowed);
      boarded.addAll(borrowed);
    } else {
      fleet.getTempUnits().removeAll(borrowed);
    }
    ProLogger.debug(
        String.format(
            "%s boards planes: %s, enemyGainOnLand=%s",
            fleet.getTerritory(), summarizeUnits(boarded), enemyGainOnLand));
    return boarded;
  }

  /**
   * Lands planes on the carriers of an ally's fleet that the enemy would gain from without them.
   */
  private void boardAlliedCarriers(final Set<Unit> idleUnits, final Set<Unit> planesAboard) {
    for (final ProTerritory zone : territoryManager.getDefendOptions().getTerritoryMap().values()) {
      if (zone.getTerritory().isWater()
          && !zone.getMaxEnemyUnits().isEmpty()
          && zone.getCantMoveUnits().stream()
              .anyMatch(Matches.unitIsCarrier().and(Matches.unitIsOwnedBy(player).negate()))
          && findEnemyGain(zone, zone.getAllDefenders()) > 0) {
        final Set<Unit> planesAboardWithAlly = new HashSet<>(planesAboard);
        final List<Unit> boarded = boardPlanes(zone, idleUnits, planesAboardWithAlly);
        if (findEnemyGain(zone, zone.getAllDefenders()) > 0) {
          zone.getTempUnits().removeAll(boarded);
        } else {
          planesAboard.addAll(boarded);
        }
      }
    }
  }

  private List<Unit> boardWhileDeckSpaceLasts(
      final ProTerritory fleet, final Collection<Unit> units) {
    final List<Unit> boarded = new ArrayList<>();
    for (final Unit u : units) {
      if (Matches.unitCanLandOnCarrier().test(u)
          && fleet.getMaxUnits().contains(u)
          && ProTransportUtils.validateCarrierCapacity(
              player,
              fleet.getTerritory(),
              fleet.getAllDefendersForCarrierCalcs(data, player),
              u)) {
        fleet.addTempUnit(u);
        boarded.add(u);
      }
    }
    return boarded;
  }

  /** Makes the other planes on land that lost some to a fleet idle if they'd only be lost there. */
  private void releasePlanesLeftBehind(final ProTerritory land) {
    final Collection<Unit> defenders = land.getAllDefenders();
    if (findEnemyGainWithoutPlanes(land, defenders) >= findEnemyGain(land, defenders)) {
      return;
    }
    final ProMyMoveOptions options = territoryManager.getDefendOptions();
    for (final Unit plane : CollectionUtils.getMatches(land.getUnits(), Matches.unitIsAir())) {
      final Set<Territory> destinations =
          options.getTerritoryMap().values().stream()
              .filter(patd -> patd.getMaxUnits().contains(plane))
              .map(ProTerritory::getTerritory)
              .collect(Collectors.toSet());
      if (destinations.size() > 1) {
        land.getUnits().remove(plane);
        options.getUnitMoveMap().put(plane, destinations);
      }
    }
  }

  /** Whether every warship that can reach a zone, and the planes that can board there, hold it. */
  private boolean holdsWithWholeFleet(final ProTerritory zone) {
    final Map<Unit, Set<Territory>> unitMoveMap =
        territoryManager.getDefendOptions().getUnitMoveMap();
    final Collection<Unit> defenders = zone.getAllDefenders();
    unitMoveMap.forEach(
        (u, destinations) -> {
          if (IS_WARSHIP.test(u)
              && destinations.contains(zone.getTerritory())
              && !defenders.contains(u)) {
            zone.addTempUnit(u);
          }
        });
    final Set<Unit> planesAboard = new HashSet<>(zone.getTempUnits());
    boardPlanes(zone, unitMoveMap.keySet(), planesAboard);
    return findEnemyGain(zone, zone.getAllDefenders()) <= 0;
  }

  /** Whether a fleet can go on to another zone where the enemy gains nothing by attacking it. */
  private boolean holdsInAnotherZone(final ProTerritory fleet) {
    final Collection<Unit> ships =
        CollectionUtils.getMatches(fleet.getTempUnits(), Matches.unitIsSea());
    return territoryManager.getDefendOptions().getTerritoryMap().values().stream()
        .filter(zone -> zone.getTerritory().isWater() && zone.isCanHold() && zone != fleet)
        .filter(zone -> zone.getMaxUnits().containsAll(ships))
        .anyMatch(
            zone -> {
              final Collection<Unit> defenders = zone.getAllDefenders();
              defenders.addAll(
                  CollectionUtils.getMatches(fleet.getTempUnits(), zone.getMaxUnits()::contains));
              return findEnemyGain(zone, defenders) <= 0;
            });
  }

  private double findEnemyGainWithoutPlanes(
      final ProTerritory patd, final Collection<Unit> defenders) {
    return findEnemyGain(patd, CollectionUtils.getMatches(defenders, Matches.unitIsNotAir()));
  }

  private double findEnemyGain(final ProTerritory patd, final Collection<Unit> defenders) {
    final ProBattleResult result = calc.calculateBattleResults(proData, patd, defenders);
    return Math.max(0, result.getTuvSwing()) + findExpectedProductionLoss(patd, result);
  }

  /**
   * Like {@link #findEnemyGain}, but below 0 by what a bad attack costs the enemy. That counts up
   * to a quarter of the value of the defenders other than planes: nobody makes an attack that costs
   * more, so more planes wouldn't help.
   */
  private double findEnemySwing(final ProTerritory patd, final Collection<Unit> defenders) {
    final ProBattleResult result = calc.calculateBattleResults(proData, patd, defenders);
    final int valueWithoutPlanes =
        TuvUtils.getTuv(
            CollectionUtils.getMatches(defenders, Matches.unitIsNotAir()),
            proData.getUnitValueMap());
    return Math.max(-valueWithoutPlanes / 4.0, result.getTuvSwing())
        + findExpectedProductionLoss(patd, result);
  }

  private static double findExpectedProductionLoss(
      final ProTerritory patd, final ProBattleResult result) {
    return result.getWinPercentage() / 100 * TerritoryAttachment.getProduction(patd.getTerritory());
  }

  /** Makes the moves planned in the temp units final and takes their units out of the options. */
  private void commitTempMoves() {
    final ProMyMoveOptions options = territoryManager.getDefendOptions();
    for (final ProTerritory t : options.getTerritoryMap().values()) {
      // Handle allied units such as fighters on carriers
      final List<Unit> alliedUnits =
          CollectionUtils.getMatches(t.getTempUnits(), Matches.unitIsOwnedBy(player).negate());
      for (final Unit alliedUnit : alliedUnits) {
        t.addCantMoveUnit(alliedUnit);
        t.getTempUnits().remove(alliedUnit);
      }
      t.addUnits(t.getTempUnits());
      t.putAllAmphibAttackMap(t.getTempAmphibAttackMap());
      for (final Unit u : t.getTempUnits()) {
        if (Matches.unitIsSeaTransport().test(u)) {
          options.getTransportMoveMap().remove(u);
          options
              .getTransportList()
              .removeIf(proTransport -> proTransport.getTransport().equals(u));
        } else {
          options.getUnitMoveMap().remove(u);
        }
      }
      for (final Unit u : t.getTempAmphibAttackMap().keySet()) {
        options.getTransportMoveMap().remove(u);
        options.getTransportList().removeIf(proTransport -> proTransport.getTransport().equals(u));
      }
      t.getTempUnits().clear();
      t.getTempAmphibAttackMap().clear();
    }
  }

  /**
   * Sea value of each water territory that can't be held, valued as if it could: a unit that
   * submerges before the enemy fires there is safe in it.
   */
  private Map<Territory, Double> findEvaderSeaValues(final List<Territory> cantHoldTerritories) {
    final Map<Territory, Double> evaderSeaValues = new HashMap<>();
    for (final Territory t : cantHoldTerritories) {
      if (t.isWater()) {
        final List<Territory> othersCantHold = new ArrayList<>(cantHoldTerritories);
        othersCantHold.remove(t);
        evaderSeaValues.putAll(
            ProTerritoryValueUtils.findSeaTerritoryValues(
                proData, player, othersCantHold, List.of(t)));
      }
    }
    return evaderSeaValues;
  }

  private boolean canEvadeEnemyAttack(final Unit u, final ProTerritory proTerritory) {
    // The strongest enemy's units aren't enough: a weaker enemy may be the one with a destroyer
    return territoryManager.getEnemyAttackOptions().getAll(proTerritory.getTerritory()).stream()
        .allMatch(
            enemy ->
                ProOddsCalculator.canSubmergeBeforeBattle(data, enemy.getMaxUnits(), List.of(u)));
  }

  private int countAlliedWarships(final ProTerritory proTerritory) {
    return CollectionUtils.countMatches(
        proTerritory.getAllDefenders(),
        Matches.unitIsOwnedBy(player)
            .negate()
            .and(Matches.unitIsSea())
            .and(Matches.unitIsSeaTransportButNotCombatSeaTransport().negate()));
  }

  /**
   * Sends each empty transport on its way to the units it can help most within {@link
   * #MAX_TRIP_TURNS}, and loads them if it gets there this turn. The rest of the trip is planned
   * again next turn.
   */
  private void sendEmptyTransportsOnPlannedTrips(
      final Map<Unit, Set<Territory>> transportMoveMap,
      final Map<Unit, Set<Territory>> unitMoveMap,
      final Set<Territory> territoriesToDefend,
      final boolean isCombatMove) {
    final Map<Territory, ProTerritory> moveMap =
        territoryManager.getDefendOptions().getTerritoryMap();
    final Predicate<Territory> canSail =
        ProMatches.territoryCanMoveSeaUnitsThrough(player, isCombatMove)
            .and(z -> !moveMap.containsKey(z) || moveMap.get(z).isCanHold());
    final List<ProTransportPlanner.Ship> ships =
        transportMoveMap.keySet().stream()
            .filter(u -> !u.isTransporting(unitTerritoryMap.get(u)))
            .filter(ProMatches.transportCanLoad())
            .filter(u -> u.getMovementLeft().intValue() > 0)
            .map(
                u ->
                    new ProTransportPlanner.Ship(
                        u, unitTerritoryMap.get(u), u.getMovementLeft().intValue()))
            .toList();
    if (ships.isEmpty()) {
      return;
    }
    final Map<List<Territory>, OptionalInt> distances = new HashMap<>();
    for (final ProTransportPlanner.Trip trip :
        ProTransportPlanner.plan(
            ships,
            findWaitingUnits(moveMap),
            findLandings(moveMap),
            (from, to) ->
                distances.computeIfAbsent(
                    List.of(from, to), zones -> seaDistance(from, to, canSail)),
            MAX_TRIP_TURNS)) {
      final Unit transport = trip.ship().transport();
      final List<Territory> path = findPath(trip, canSail);
      final int stepsToCargo = path.indexOf(trip.loadZone());
      final int moves = trip.ship().movesPerTurn();
      final boolean loadsNow =
          stepsToCargo <= moves
              && unitMoveMap.keySet().containsAll(trip.cargo())
              && trip.cargo().stream()
                  .allMatch(
                      ProMatches.unitIsOwnedTransportableUnitAndCanBeLoaded(
                          player, transport, isCombatMove));
      final Territory stop = path.get(Math.min(moves, loadsNow ? path.size() - 1 : stepsToCargo));
      final ProTerritory stopData = moveMap.get(stop);
      if (stopData == null || !stopData.isCanHold()) {
        continue;
      }
      if (loadsNow) {
        final ProTerritory landing = moveMap.get(trip.landing().land());
        final ProTerritory destination =
            stop.equals(trip.unloadZone()) && landing != null ? landing : stopData;
        destination.addTempUnits(trip.cargo());
        destination.putTempAmphibAttackMap(transport, trip.cargo());
        destination.getTransportTerritoryMap().put(transport, stop);
        trip.cargo().forEach(unitMoveMap::remove);
      } else {
        stopData.addTempUnit(transport);
      }
      transportMoveMap.remove(transport);
      territoriesToDefend.add(stop);
      ProLogger.trace(
          String.format(
              "%s goes to %s for %s in %s, to land them in %s in %s turns",
              transport,
              stop,
              trip.cargo(),
              trip.pile().land(),
              trip.landing().land(),
              trip.turns()));
    }
  }

  /** The zones of a trip in order, from the transport's own zone to the unload zone. */
  private List<Territory> findPath(
      final ProTransportPlanner.Trip trip, final Predicate<Territory> canSail) {
    final List<Territory> path = new ArrayList<>(List.of(trip.ship().zone()));
    for (final Territory next : List.of(trip.loadZone(), trip.unloadZone())) {
      final Territory last = path.get(path.size() - 1);
      if (!last.equals(next)) {
        path.addAll(findSeaRoute(last, next, canSail).orElseThrow().getSteps());
      }
    }
    return path;
  }

  private OptionalInt seaDistance(
      final Territory from, final Territory to, final Predicate<Territory> canSail) {
    return from.equals(to)
        ? OptionalInt.of(0)
        : findSeaRoute(from, to, canSail).stream().mapToInt(Route::numberOfSteps).findFirst();
  }

  private Optional<Route> findSeaRoute(
      final Territory from, final Territory to, final Predicate<Territory> canSail) {
    return data.getMap().getRouteForUnits(from, to, canSail, List.of(), player);
  }

  /**
   * Own units on a coast that no move needs, with the units bought for it this turn. Transports
   * can't load in a zone with enemy units, so those zones are left out.
   */
  private List<ProTransportPlanner.Pile> findWaitingUnits(
      final Map<Territory, ProTerritory> moveMap) {
    final Set<Unit> assigned = new HashSet<>();
    for (final ProTerritory t : moveMap.values()) {
      assigned.addAll(t.getUnits());
      assigned.addAll(t.getTempUnits());
    }
    final Predicate<Unit> isCargo =
        ProMatches.unitIsOwnedTransportableUnit(player)
            .and(Matches.unitIsAaForAnything().negate())
            .and(not(assigned::contains));
    final List<ProTransportPlanner.Pile> piles = new ArrayList<>();
    coastValues.forEach(
        (land, value) -> {
          final Set<Territory> loadZones =
              data.getMap()
                  .getNeighbors(
                      land,
                      Matches.territoryIsWater()
                          .and(Matches.territoryHasEnemyUnits(player).negate()));
          final List<Unit> readyNow = land.getMatches(isCargo.and(Matches.unitHasNotMoved()));
          if (!readyNow.isEmpty()) {
            piles.add(new ProTransportPlanner.Pile(land, loadZones, readyNow, value, 0));
          }
          final List<Unit> readyNextTurn =
              land.getMatches(isCargo.and(Matches.unitHasNotMoved().negate()));
          readyNextTurn.addAll(
              CollectionUtils.getMatches(unitsToPlace.getOrDefault(land, List.of()), isCargo));
          if (!readyNextTurn.isEmpty()) {
            piles.add(new ProTransportPlanner.Pile(land, loadZones, readyNextTurn, value, 1));
          }
        });
    return piles;
  }

  private List<ProTransportPlanner.Landing> findLandings(
      final Map<Territory, ProTerritory> moveMap) {
    return coastValues.entrySet().stream()
        .filter(e -> e.getValue() > 0)
        .filter(e -> !moveMap.containsKey(e.getKey()) || moveMap.get(e.getKey()).isCanHold())
        .map(
            e ->
                new ProTransportPlanner.Landing(
                    e.getKey(), findNeighborZones(e.getKey()), e.getValue()))
        .toList();
  }

  private Set<Territory> findNeighborZones(final Territory land) {
    return data.getMap().getNeighbors(land, Matches.territoryIsWater());
  }

  private Set<Territory> findAlliedCoasts() {
    return data.getMap().getTerritories().stream()
        .filter(ProMatches.territoryCanMoveLandUnitsAndIsAllied(player))
        .filter(t -> !findNeighborZones(t).isEmpty())
        .collect(Collectors.toSet());
  }

  private static Map<Territory, List<Unit>> findUnitsToPlace(
      final @Nullable Map<Territory, ProPurchaseTerritory> purchaseTerritories) {
    final Map<Territory, List<Unit>> units = new HashMap<>();
    if (purchaseTerritories != null) {
      for (final ProPurchaseTerritory factory : purchaseTerritories.values()) {
        for (final ProPlaceTerritory place : factory.getCanPlaceTerritories()) {
          units
              .computeIfAbsent(place.getTerritory(), t -> new ArrayList<>())
              .addAll(place.getPlaceUnits());
        }
      }
    }
    return units;
  }

  private void moveUnitsToBestTerritories(
      final boolean isCombatMove, final Map<Territory, Double> evaderSeaValueMap) {
    final Map<Territory, ProTerritory> moveMap =
        territoryManager.getDefendOptions().getTerritoryMap();
    final Map<Unit, Set<Territory>> unitMoveMap =
        territoryManager.getDefendOptions().getUnitMoveMap();
    final Map<Unit, Set<Territory>> transportMoveMap =
        territoryManager.getDefendOptions().getTransportMoveMap();
    final List<ProTransport> transportMapList =
        territoryManager.getDefendOptions().getTransportList();

    while (true) {
      ProLogger.info("Move units to best value territories");
      final Set<Territory> territoriesToDefend = new HashSet<>();
      final Map<Unit, Set<Territory>> currentUnitMoveMap = new HashMap<>(unitMoveMap);
      final Map<Unit, Set<Territory>> currentTransportMoveMap = new HashMap<>(transportMoveMap);
      final List<ProTransport> currentTransportMapList = new ArrayList<>(transportMapList);

      // Reset lists
      for (final ProTerritory t : moveMap.values()) {
        t.getTempUnits().clear();
        for (final Unit transport : t.getTempAmphibAttackMap().keySet()) {
          t.getTransportTerritoryMap().remove(transport);
        }
        t.getTempAmphibAttackMap().clear();
        t.setBattleResult(null);
      }

      ProLogger.debug("Move amphib units");

      // Transport amphib units to best territory
      for (final Iterator<ProTransport> it = currentTransportMapList.iterator(); it.hasNext(); ) {
        final ProTransport amphibData = it.next();
        final Unit transport = amphibData.getTransport();

        // Get all units that have already moved
        final List<Unit> alreadyMovedUnits = new ArrayList<>();
        for (final ProTerritory t : moveMap.values()) {
          alreadyMovedUnits.addAll(t.getUnits());
          alreadyMovedUnits.addAll(t.getTempUnits());
        }

        // Transport amphib units to best land territory
        ProTerritory maxValueTerritory = null;
        List<Unit> maxAmphibUnitsToAdd = null;
        double maxValue = Double.MIN_VALUE;
        double maxSeaValue = 0;
        Territory maxUnloadFromTerritory = null;
        for (final Territory t : amphibData.getTransportMap().keySet()) {
          final ProTerritory proTerritory = moveMap.get(t);
          if (proTerritory.getValue() >= maxValue) {
            // Find units to load
            final Set<Territory> territoriesCanLoadFrom = amphibData.getTransportMap().get(t);
            final List<Unit> amphibUnitsToAdd =
                ProTransportUtils.getUnitsToTransportThatCantMoveToHigherValue(
                    player,
                    transport,
                    proData,
                    territoriesCanLoadFrom,
                    alreadyMovedUnits,
                    moveMap,
                    currentUnitMoveMap,
                    proTerritory.getValue());
            if (amphibUnitsToAdd.isEmpty()) {
              continue;
            }

            // Find best territory to move transport
            final Set<Territory> loadFromTerritories = new HashSet<>();
            for (final Unit u : amphibUnitsToAdd) {
              loadFromTerritories.add(unitTerritoryMap.get(u));
            }
            final Set<Territory> territoriesToMoveTransport =
                data.getMap()
                    .getNeighbors(t, ProMatches.territoryCanMoveSeaUnits(player, isCombatMove));
            for (final Territory territoryToMoveTransport : territoriesToMoveTransport) {
              final ProTerritory proDestination = moveMap.get(territoryToMoveTransport);
              if (amphibData.getSeaTransportMap().containsKey(territoryToMoveTransport)
                  && amphibData
                      .getSeaTransportMap()
                      .get(territoryToMoveTransport)
                      .containsAll(loadFromTerritories)
                  && proDestination != null
                  && proDestination.isCanHold()
                  && (proTerritory.getValue() > maxValue
                      || proDestination.getValue() > maxSeaValue)) {
                maxValueTerritory = proTerritory;
                maxAmphibUnitsToAdd = amphibUnitsToAdd;
                maxValue = proTerritory.getValue();
                maxSeaValue = proDestination.getValue();
                maxUnloadFromTerritory = territoryToMoveTransport;
              }
            }
          }
        }
        if (maxValueTerritory != null) {
          ProLogger.trace(
              String.format(
                  "%s moved to %s and unloading to best land at %s with %s, value=%s",
                  transport,
                  maxUnloadFromTerritory,
                  maxValueTerritory.getTerritory(),
                  maxAmphibUnitsToAdd,
                  maxValue));
          maxValueTerritory.addTempUnits(maxAmphibUnitsToAdd);
          maxValueTerritory.putTempAmphibAttackMap(transport, maxAmphibUnitsToAdd);
          maxValueTerritory.getTransportTerritoryMap().put(transport, maxUnloadFromTerritory);
          currentTransportMoveMap.remove(transport);
          for (final Unit unit : maxAmphibUnitsToAdd) {
            currentUnitMoveMap.remove(unit);
          }
          territoriesToDefend.add(maxUnloadFromTerritory);
          it.remove();
          continue;
        }

        // Transport amphib units to best sea territory
        for (final Territory t : amphibData.getSeaTransportMap().keySet()) {
          final ProTerritory proTerritory = moveMap.get(t);
          if (proTerritory != null && proTerritory.getValue() > maxValue) {
            // Find units to load
            final Set<Territory> territoriesCanLoadFrom =
                new HashSet<>(amphibData.getSeaTransportMap().get(t));
            // Don't transport adjacent units
            territoriesCanLoadFrom.removeAll(data.getMap().getNeighbors(t));
            final List<Unit> amphibUnitsToAdd =
                ProTransportUtils.getUnitsToTransportThatCantMoveToHigherValue(
                    player,
                    transport,
                    proData,
                    territoriesCanLoadFrom,
                    alreadyMovedUnits,
                    moveMap,
                    currentUnitMoveMap,
                    0.1);
            if (!amphibUnitsToAdd.isEmpty()) {
              maxValueTerritory = proTerritory;
              maxAmphibUnitsToAdd = amphibUnitsToAdd;
              maxValue = proTerritory.getValue();
            }
          }
        }
        if (maxValueTerritory != null) {
          Predicate<Territory> canMove = ProMatches.territoryCanMoveLandUnitsAndIsAllied(player);
          Predicate<Territory> isAdjacentToEnemy =
              ProMatches.territoryIsOrAdjacentToEnemyNotNeutralLand(player);
          ProTerritory unloadToTerritory = null;
          int maxNumSeaNeighbors = 0;
          for (final Territory possibleUnloadTerritory : maxValueTerritory.getNeighbors(canMove)) {
            final ProTerritory proTerritory = moveMap.get(possibleUnloadTerritory);
            if (proTerritory != null
                && (proTerritory.isCanHold() || !isAdjacentToEnemy.test(possibleUnloadTerritory))) {
              int numSeaNeighbors = proTerritory.getNeighbors(Matches.territoryIsWater()).size();
              if (numSeaNeighbors > maxNumSeaNeighbors) {
                unloadToTerritory = proTerritory;
                maxNumSeaNeighbors = numSeaNeighbors;
              }
            }
          }
          if (unloadToTerritory != null) {
            unloadToTerritory.addTempUnits(maxAmphibUnitsToAdd);
            unloadToTerritory.putTempAmphibAttackMap(transport, maxAmphibUnitsToAdd);
            unloadToTerritory
                .getTransportTerritoryMap()
                .put(transport, maxValueTerritory.getTerritory());
            ProLogger.trace(
                String.format(
                    "%s moved to best sea at %s and unloading to %s with %s, value=%s",
                    transport,
                    maxValueTerritory.getTerritory(),
                    unloadToTerritory.getTerritory(),
                    maxAmphibUnitsToAdd,
                    maxValue));
          } else {
            maxValueTerritory.addTempUnits(maxAmphibUnitsToAdd);
            maxValueTerritory.putTempAmphibAttackMap(transport, maxAmphibUnitsToAdd);
            maxValueTerritory
                .getTransportTerritoryMap()
                .put(transport, maxValueTerritory.getTerritory());
            ProLogger.trace(
                String.format(
                    "%s moved to best sea at %s with %s, value=%s",
                    transport, maxValueTerritory.getTerritory(), maxAmphibUnitsToAdd, maxValue));
          }
          currentTransportMoveMap.remove(transport);
          for (final Unit unit : maxAmphibUnitsToAdd) {
            currentUnitMoveMap.remove(unit);
          }
          territoriesToDefend.add(maxValueTerritory.getTerritory());
          it.remove();
        }
      }

      if (proData.isBeta()) {
        sendEmptyTransportsOnPlannedTrips(
            currentTransportMoveMap, currentUnitMoveMap, territoriesToDefend, isCombatMove);
      }

      ProLogger.debug("Move empty transports to best loading territory");

      // Move remaining transports to best loading territory if safe
      // TODO: consider which territory is 'safest'
      for (final Iterator<Unit> it = currentTransportMoveMap.keySet().iterator(); it.hasNext(); ) {
        final Unit transport = it.next();
        final Territory currentTerritory = unitTerritoryMap.get(transport);
        final int moves = transport.getMovementLeft().intValue();
        if (transport.isTransporting(currentTerritory) || moves <= 0) {
          continue;
        }
        final List<ProTerritory> priorizitedLoadTerritories = new ArrayList<>();
        for (final Territory t : moveMap.keySet()) {
          final ProTerritory proTerritory = moveMap.get(t);
          // Check if land with adjacent sea that can be reached and that I'm not already adjacent
          // to
          final boolean territoryHasTransportableUnits =
              Matches.territoryHasUnitsThatMatch(
                      ProMatches.unitIsOwnedTransportableUnitAndCanBeLoaded(
                          player, transport, isCombatMove))
                  .test(t);
          final int distance =
              data.getMap()
                  .getDistanceIgnoreEndForCondition(
                      currentTerritory, t, ProMatches.territoryCanMoveSeaUnits(player, true));
          final boolean hasSeaNeighbor =
              Matches.territoryHasNeighborMatching(data.getMap(), Matches.territoryIsWater())
                  .test(t);
          final boolean hasFactory =
              ProMatches.territoryHasInfraFactoryAndIsOwnedLand(player).test(t);
          if (!t.isWater()
              && hasSeaNeighbor
              && distance > 0
              && !(distance == 1 && territoryHasTransportableUnits && !hasFactory)) {

            // TODO: add calculation of transports vs units
            final double territoryValue = proTerritory.getValue();
            final int numUnitsToLoad =
                CollectionUtils.getMatches(
                        proTerritory.getAllDefenders(),
                        ProMatches.unitIsOwnedTransportableUnit(player))
                    .size();
            final boolean hasUnconqueredFactory =
                ProMatches.territoryHasInfraFactoryAndIsOwnedLand(player).test(t)
                    && !AbstractMoveDelegate.getBattleTracker(data).wasConquered(t);
            int factoryProduction = 0;
            if (hasUnconqueredFactory) {
              factoryProduction = TerritoryAttachment.getProduction(t);
            }
            final int numTurnsAway = ProScoring.turnsAway(distance, moves);
            final double value =
                ProScoring.loadValue(
                    territoryValue, numTurnsAway, numUnitsToLoad, factoryProduction);
            ProLogger.trace(
                t
                    + " load value "
                    + value
                    + " via territoryValue="
                    + territoryValue
                    + " numTurnsAway="
                    + numTurnsAway
                    + " numUnitsToLoad="
                    + numUnitsToLoad
                    + " factoryProduction="
                    + factoryProduction);
            proTerritory.setLoadValue(value);
            priorizitedLoadTerritories.add(proTerritory);
          }
        }

        // Sort prioritized territories
        priorizitedLoadTerritories.sort(Comparator.comparingDouble(ProTerritory::getLoadValue));

        // Move towards best loading territory if route is safe
        for (final ProTerritory patd : priorizitedLoadTerritories) {
          boolean movedTransport = false;
          final Set<Territory> cantHoldTerritories = new HashSet<>();
          while (true) {
            final Predicate<Territory> match =
                ProMatches.territoryCanMoveSeaUnitsThrough(player, isCombatMove)
                    .and(not(cantHoldTerritories::contains));
            final Optional<Route> optionalRoute =
                data.getMap()
                    .getRouteForUnits(
                        currentTerritory, patd.getTerritory(), match, List.of(transport), player);
            if (optionalRoute.isEmpty()) {
              break;
            }
            final List<Territory> territories = optionalRoute.get().getAllTerritories();
            territories.remove(territories.size() - 1);
            final Territory moveToTerritory =
                territories.get(Math.min(territories.size() - 1, moves));
            final ProTerritory patd2 = moveMap.get(moveToTerritory);
            if (patd2 != null && patd2.isCanHold()) {
              ProLogger.trace(
                  transport
                      + " moved towards best loading territory "
                      + patd.getTerritory()
                      + " and moved to "
                      + moveToTerritory);
              patd2.addTempUnit(transport);
              territoriesToDefend.add(moveToTerritory);
              it.remove();
              movedTransport = true;
              break;
            }
            if (!cantHoldTerritories.add(moveToTerritory)) {
              break;
            }
          }
          if (movedTransport) {
            break;
          }
        }
      }

      ProLogger.debug("Move remaining transports to safest territory");

      // Move remaining transports to safest territory
      for (final Iterator<Unit> it = currentTransportMoveMap.keySet().iterator(); it.hasNext(); ) {
        final Unit transport = it.next();

        // Get all units that have already moved
        final List<Unit> alreadyMovedUnits = new ArrayList<>();
        for (final ProTerritory t : moveMap.values()) {
          alreadyMovedUnits.addAll(t.getUnits());
        }

        // Find safest territory
        final Optional<ProScoring.Scored<Territory>> safest =
            ProScoring.lowestScoring(
                currentTransportMoveMap.get(transport),
                t -> {
                  final ProTerritory proTerritory = moveMap.get(t);
                  final List<Unit> attackers = proTerritory.getMaxEnemyUnits();
                  final List<Unit> defenders = proTerritory.getMaxDefenders();
                  defenders.removeAll(alreadyMovedUnits);
                  defenders.addAll(proTerritory.getUnits());
                  defenders.removeAll(
                      ProTransportUtils.getAirThatCantLandOnCarrier(player, t, defenders));
                  final double strengthDifference =
                      ProBattleUtils.estimateStrengthDifference(t, attackers, defenders);

                  // TODO: add logic to move towards closest factory
                  ProLogger.trace(
                      transport
                          + " at "
                          + t
                          + ", strengthDifference="
                          + strengthDifference
                          + ", attackers="
                          + attackers
                          + ", defenders="
                          + defenders);
                  return strengthDifference;
                });
        if (safest.isEmpty()) {
          continue;
        }
        final Territory minTerritory = safest.get().item();
        final double minStrengthDifference = safest.get().score();
        // If transporting units then unload to safe territory
        // TODO: consider which is 'safest'
        final List<Unit> amphibUnits = transport.getTransporting();
        if (!amphibUnits.isEmpty()) {
          final Set<Territory> possibleUnloadTerritories =
              data.getMap()
                  .getNeighbors(
                      minTerritory, ProMatches.territoryCanMoveLandUnitsAndIsAllied(player));
          final ProTerritory proDestination;
          if (!possibleUnloadTerritories.isEmpty()) {
            // Find best unload territory
            Territory unloadToTerritory =
                possibleUnloadTerritories.stream()
                    .filter(t -> canHold(moveMap, t))
                    .findAny()
                    .orElse(CollectionUtils.getAny(possibleUnloadTerritories));
            proDestination = proData.getProTerritory(moveMap, unloadToTerritory);
            ProLogger.trace(
                String.format(
                    "%s moved to safest territory at %s and unloading to %s with %s, "
                        + "strengthDifference=%s",
                    transport,
                    minTerritory,
                    unloadToTerritory,
                    amphibUnits,
                    minStrengthDifference));
          } else {
            // Move transport with units since no unload options
            proDestination = proData.getProTerritory(moveMap, minTerritory);
            ProLogger.trace(
                String.format(
                    "%s moved to safest territory at %s with %s, strengthDifference=%s",
                    transport, minTerritory, amphibUnits, minStrengthDifference));
          }
          proDestination.addTempUnits(amphibUnits);
          proDestination.putTempAmphibAttackMap(transport, amphibUnits);
          proDestination.getTransportTerritoryMap().put(transport, minTerritory);
          for (final Unit unit : amphibUnits) {
            currentUnitMoveMap.remove(unit);
          }
        } else {
          // If not transporting units
          ProLogger.trace(
              transport
                  + " moved to safest territory at "
                  + minTerritory
                  + ", strengthDifference="
                  + minStrengthDifference);
          moveMap.get(minTerritory).addTempUnit(transport);
        }
        it.remove();
      }

      // Get all transport final territories
      ProMoveUtils.calculateAmphibRoutes(proData, player, moveMap, isCombatMove);
      for (final ProTerritory t : moveMap.values()) {
        for (final Map.Entry<Unit, Territory> entry : t.getTransportTerritoryMap().entrySet()) {
          final ProTerritory territory = moveMap.get(entry.getValue());
          if (territory != null) {
            territory.addTempUnit(entry.getKey());
          }
        }
      }

      ProLogger.debug("Move sea units");

      // Move sea units to defend transports
      for (final Iterator<Unit> it = currentUnitMoveMap.keySet().iterator(); it.hasNext(); ) {
        final Unit u = it.next();
        if (!Matches.unitIsSea().test(u)) {
          continue;
        }

        for (final Territory t : currentUnitMoveMap.get(u)) {
          final ProTerritory proTerritory = moveMap.get(t);
          if (proTerritory.isCanHold()
              && proTerritory.getAllDefenders().stream()
                  .anyMatch(ProMatches.unitIsOwnedTransport(player))
              && ProTransportUtils.checkTransportDefense(proData, calc, proTerritory)) {
            ProLogger.trace(u + " added sea to defend transport at " + t);
            proTerritory.addTempUnit(u);
            proTerritory.setBattleResult(null);
            territoriesToDefend.add(t);
            moveAlliedCarriedFighters(u, proTerritory);
            it.remove();
            break;
          }
        }
      }

      // Move air units to defend transports
      for (final Iterator<Unit> it = currentUnitMoveMap.keySet().iterator(); it.hasNext(); ) {
        final Unit u = it.next();
        if (!Matches.unitCanLandOnCarrier().test(u)) {
          continue;
        }
        for (final Territory t : currentUnitMoveMap.get(u)) {
          final ProTerritory proTerritory = moveMap.get(t);
          if (t.isWater()
              && proTerritory.isCanHold()
              && proTerritory.getAllDefenders().stream()
                  .anyMatch(ProMatches.unitIsOwnedTransport(player))
              && ProTransportUtils.validateCarrierCapacity(
                  player, t, proTerritory.getAllDefendersForCarrierCalcs(data, player), u)
              && ProTransportUtils.checkTransportDefense(proData, calc, proTerritory)) {
            ProLogger.trace(u + " added air to defend transport at " + t);
            proTerritory.addTempUnit(u);
            proTerritory.setBattleResult(null);
            territoriesToDefend.add(t);
            it.remove();
            break;
          }
        }
      }

      // Move sea units to best location or safest location
      for (final Iterator<Unit> it = currentUnitMoveMap.keySet().iterator(); it.hasNext(); ) {
        final Unit u = it.next();
        if (!Matches.unitIsSea().test(u)) {
          continue;
        }
        Territory maxValueTerritory = null;
        double maxValue = 0;
        // A damaged ship only heals at a facility, so prefer a safe one; fall back to any zone if
        // none has positive value
        final Set<Territory> repairTerritories =
            proData.isBeta()
                ? ProRepairUtils.findRepairTerritories(player, u, currentUnitMoveMap.get(u))
                    .stream()
                    .filter(t -> moveMap.get(t).isCanHold())
                    .collect(Collectors.toSet())
                : Set.of();
        final List<Collection<Territory>> candidatePasses =
            repairTerritories.isEmpty()
                ? List.of(currentUnitMoveMap.get(u))
                : List.of(repairTerritories, currentUnitMoveMap.get(u));
        for (final Collection<Territory> candidates : candidatePasses) {
          for (final Territory t : candidates) {
            final ProTerritory proTerritory = moveMap.get(t);
            final boolean isSafeForEvader =
                !proTerritory.isCanHold()
                    && evaderSeaValueMap.containsKey(t)
                    && canEvadeEnemyAttack(u, proTerritory);
            if (proTerritory.isCanHold() || isSafeForEvader) {
              final int transports =
                  CollectionUtils.countMatches(
                      proTerritory.getAllDefenders(), ProMatches.unitIsOwnedTransport(player));
              // An evader adds defense to an allied fleet at little risk
              final double seaValue =
                  isSafeForEvader
                      ? (1 + countAlliedWarships(proTerritory)) * evaderSeaValueMap.get(t)
                      : proTerritory.getSeaValue();
              final double value =
                  ProScoring.seaUnitValue(transports, seaValue, proTerritory.getValue());
              ProLogger.trace(
                  String.format(
                      "%s, value=%s, seaValue=%s, tValue=%s, transports=%s, isSafeForEvader=%s",
                      t, value, seaValue, proTerritory.getValue(), transports, isSafeForEvader));
              if (value > maxValue) {
                maxValue = value;
                maxValueTerritory = t;
              }
            }
          }
          if (maxValueTerritory != null) {
            break;
          }
        }
        if (maxValueTerritory != null) {
          ProTerritory to = moveMap.get(maxValueTerritory);
          ProLogger.trace(
              u + " added to best territory " + maxValueTerritory + ", value=" + maxValue);
          to.addTempUnit(u);
          to.setBattleResult(null);
          // A can't-hold territory would fail the defense re-check on every pass and never settle
          if (to.isCanHold()) {
            territoriesToDefend.add(maxValueTerritory);
          }
          moveAlliedCarriedFighters(u, to);
          it.remove();
        } else {
          // Get all units that have already moved
          final List<Unit> alreadyMovedUnits = new ArrayList<>();
          for (final ProTerritory t : moveMap.values()) {
            alreadyMovedUnits.addAll(t.getUnits());
          }

          // Find safest territory
          final Optional<ProScoring.Scored<Territory>> safest =
              ProScoring.lowestScoring(
                  currentUnitMoveMap.get(u),
                  t -> strengthDifferenceWithoutMovedUnits(moveMap.get(t), alreadyMovedUnits));
          if (safest.isPresent()) {
            final Territory minTerritory = safest.get().item();
            final double minStrengthDifference = safest.get().score();
            ProTerritory to = moveMap.get(minTerritory);
            ProLogger.trace(
                String.format(
                    "%s moved to safest territory at %s, strengthDifference=%s",
                    u, minTerritory, minStrengthDifference));
            to.addTempUnit(u);
            to.setBattleResult(null);
            moveAlliedCarriedFighters(u, to);
            it.remove();
          } else {
            final Territory currentTerritory = unitTerritoryMap.get(u);
            ProLogger.trace(
                u + " added to current territory since no better options at " + currentTerritory);
            moveMap.get(currentTerritory).addTempUnit(u);
            moveMap.get(currentTerritory).setBattleResult(null);
            it.remove();
          }
        }
      }

      // Determine if all defenses are successful
      ProLogger.debug("Checking if all sea moves are safe for " + territoriesToDefend);
      boolean areSuccessful = true;
      final List<ProTerritory> cantHold = new ArrayList<>();
      final Set<Unit> planesAboard = new HashSet<>();
      for (final Territory t : territoriesToDefend) {
        final ProTerritory proTerritory = moveMap.get(t);
        // Find result with temp units
        final ProBattleResult resultWithoutPlanes =
            calc.calculateBattleResults(proData, proTerritory);
        final List<Unit> boardedPlanes =
            proData.isBeta() && t.isWater() && !proTerritory.getMaxEnemyUnits().isEmpty()
                ? boardPlanes(proTerritory, currentUnitMoveMap.keySet(), planesAboard)
                : List.of();
        final ProBattleResult result =
            boardedPlanes.isEmpty()
                ? resultWithoutPlanes
                : calc.calculateBattleResults(proData, proTerritory);
        proTerritory.setBattleResult(result);
        final double extraUnitValue =
            TuvUtils.getTuv(proTerritory.getTempUnits(), proData.getUnitValueMap());
        final double holdValue =
            ProScoring.holdValue(result.getTuvSwing(), extraUnitValue, t.isWater());

        // Find min result without temp units
        final Collection<Unit> defendingUnits = proTerritory.getAllDefenders();
        final List<Unit> minDefendingUnits = new ArrayList<>(defendingUnits);
        minDefendingUnits.removeAll(proTerritory.getTempUnits());
        final ProBattleResult minResult =
            calc.calculateBattleResults(proData, proTerritory, minDefendingUnits);

        // Check if territory is worth defending with temp units
        if (holdValue > minResult.getTuvSwing()
            || (proData.isBeta()
                && t.isWater()
                && result.getTuvSwing() > minResult.getTuvSwing()
                && holdsInAnotherZone(proTerritory))
            || (t.isWater()
                && !minDefendingUnits.isEmpty()
                && isLostForMore(proTerritory, result, minResult))) {
          areSuccessful = false;
          cantHold.add(proTerritory);
          // The next zone checked may hold with the planes that couldn't save this one
          planesAboard.removeAll(boardedPlanes);
          ProLogger.trace(
              String.format(
                  "%s unable to defend so removing with holdValue=%s, minTUVSwing=%s, defenders=%s,"
                      + " enemyAttackers=%s",
                  t,
                  holdValue,
                  minResult.getTuvSwing(),
                  summarizeUnits(defendingUnits),
                  summarizeUnits(proTerritory.getMaxEnemyUnits())));
        }
        ProLogger.trace(
            String.format(
                "%s, holdValue=%s, minTUVSwing=%s",
                proTerritory.getResultString(), holdValue, minResult.getTuvSwing()));
      }

      // Determine whether to try more territories, remove a territory, or end
      if (areSuccessful) {
        if (proData.isBeta()) {
          boardAlliedCarriers(currentUnitMoveMap.keySet(), planesAboard);
        }
        for (final ProTerritory land : moveMap.values()) {
          if (land.getUnits().removeAll(planesAboard)) {
            land.setBattleResult(null);
            releasePlanesLeftBehind(land);
          }
        }
        break;
      }
      if (proData.isBeta() && cantHold.size() > 1) {
        // The ships of the other zones have to go somewhere else now, so they may join up in one
        cantHold.stream()
            .filter(zone -> zone.getTerritory().isWater())
            .filter(this::holdsWithWholeFleet)
            .max(Comparator.comparingDouble(ProTerritory::getSeaValue))
            .ifPresent(cantHold::remove);
      }
      for (final ProTerritory proTerritory : cantHold) {
        proTerritory.setCanHold(false);
        proTerritory.setValue(0);
        proTerritory.setSeaValue(0);
      }
    }

    commitTempMoves();

    final Map<Unit, Set<Territory>> landOptions = new HashMap<>(unitMoveMap);
    landOptions.keySet().removeIf(Matches.unitIsNotLand());
    moveLandUnits();
    moveAirUnits();
    while (proData.isBeta() && leaveLostLand(landOptions)) {
      moveLandUnits();
    }
  }

  private void moveLandUnits() {
    final Map<Territory, ProTerritory> moveMap =
        territoryManager.getDefendOptions().getTerritoryMap();
    final Map<Unit, Set<Territory>> unitMoveMap =
        territoryManager.getDefendOptions().getUnitMoveMap();

    ProLogger.info("Move land units");

    // Move land units to territory with highest value and highest transport capacity
    // TODO: consider if territory ends up being safe
    final Predicate<Territory> canMoveSeaUnits = ProMatches.territoryCanMoveSeaUnits(player, true);
    final List<Unit> addedUnits = new ArrayList<>();
    for (final Unit u : unitMoveMap.keySet()) {
      if (!Matches.unitIsLand().test(u) || addedUnits.contains(u)) {
        continue;
      }
      Territory maxValueTerritory = null;
      double maxValue = 0;
      int maxNeedAmphibUnitValue = Integer.MIN_VALUE;
      for (final Territory t : unitMoveMap.get(u)) {
        final ProTerritory proTerritory = moveMap.get(t);
        if (proTerritory.isCanHold() && proTerritory.getValue() >= maxValue) {
          // Find transport capacity of neighboring (distance 1) transports
          final Set<Territory> seaNeighbors = data.getMap().getNeighbors(t, canMoveSeaUnits);
          int transportCapacity1 = 0;
          for (Unit tr : ProTransportUtils.getTransports(player, moveMap, seaNeighbors)) {
            transportCapacity1 += tr.getUnitAttachment().getTransportCapacity();
          }

          // Find transport capacity of nearby (distance 2) transports
          final Set<Territory> nearbySeaTerritories =
              data.getMap().getNeighbors(t, 2, canMoveSeaUnits);
          nearbySeaTerritories.removeAll(seaNeighbors);
          int transportCapacity2 = 0;
          for (Unit tr : ProTransportUtils.getTransports(player, moveMap, nearbySeaTerritories)) {
            transportCapacity2 += tr.getUnitAttachment().getTransportCapacity();
          }
          final List<Unit> unitsToTransport =
              CollectionUtils.getMatches(
                  proTerritory.getAllDefenders(), ProMatches.unitIsOwnedTransportableUnit(player));

          // Find transport cost of potential amphib units
          int transportCost = 0;
          for (final Unit unit : unitsToTransport) {
            transportCost += unit.getUnitAttachment().getTransportCost();
          }

          // Find territory that needs amphib units that most
          final int needAmphibUnitValue =
              ProScoring.amphibUnitNeed(
                  transportCapacity1,
                  transportCapacity2,
                  transportCost,
                  ProMatches.territoryHasInfraFactoryAndIsOwnedLandAdjacentToSea(player).test(t),
                  data.getMap().getNeighbors(t, canMoveSeaUnits).size());
          if (proTerritory.getValue() > maxValue || needAmphibUnitValue > maxNeedAmphibUnitValue) {
            maxValue = proTerritory.getValue();
            maxNeedAmphibUnitValue = needAmphibUnitValue;
            maxValueTerritory = t;
          }
        }
      }
      if (maxValueTerritory != null) {
        ProLogger.trace(
            String.format(
                "%s moved to %s with value=%s, needAmphibUnitValue=%s",
                u, maxValueTerritory, maxValue, maxNeedAmphibUnitValue));
        final List<Unit> unitsToAdd = ProTransportUtils.getUnitsToAdd(proData, u, moveMap);
        moveMap.get(maxValueTerritory).addUnits(unitsToAdd);
        addedUnits.addAll(unitsToAdd);
      }
    }
    unitMoveMap.keySet().removeAll(addedUnits);

    // Move land units towards nearest factory that is adjacent to the sea
    final Collection<Territory> myFactoriesAdjacentToSea =
        CollectionUtils.getMatches(
            data.getMap().getTerritories(),
            ProMatches.territoryHasInfraFactoryAndIsOwnedLandAdjacentToSea(player));
    final Predicate<Territory> canMoveLandUnits =
        ProMatches.territoryCanMoveLandUnits(player, true);
    for (final Unit u : unitMoveMap.keySet()) {
      if (!Matches.unitIsLand().test(u) || addedUnits.contains(u)) {
        continue;
      }
      int minDistance = Integer.MAX_VALUE;
      Territory minTerritory = null;
      for (final Territory t : unitMoveMap.get(u)) {
        if (!moveMap.get(t).isCanHold()) {
          continue;
        }
        for (final Territory factory : myFactoriesAdjacentToSea) {
          int distance = data.getMap().getDistance(t, factory, canMoveLandUnits);
          if (distance < 0) {
            distance = 10 * data.getMap().getDistance(t, factory);
          }
          if (distance >= 0 && distance < minDistance) {
            minDistance = distance;
            minTerritory = t;
          }
        }
      }
      if (minTerritory != null) {
        ProLogger.trace(
            u.getType().getName()
                + " moved towards closest factory adjacent to sea at "
                + minTerritory.getName());
        final List<Unit> unitsToAdd = ProTransportUtils.getUnitsToAdd(proData, u, moveMap);
        moveMap.get(minTerritory).addUnits(unitsToAdd);
        addedUnits.addAll(unitsToAdd);
      }
    }
    unitMoveMap.keySet().removeAll(addedUnits);

    ProLogger.info("Move land units to safest territory");

    // Move any remaining land units to safest territory (this is rarely used)
    for (final Unit u : unitMoveMap.keySet()) {
      if (!Matches.unitIsLand().test(u) || addedUnits.contains(u)) {
        continue;
      }

      // Get all units that have already moved
      final List<Unit> alreadyMovedUnits =
          moveMap.values().stream()
              .map(ProTerritory::getUnits)
              .flatMap(Collection::stream)
              .collect(Collectors.toList());

      // Find safest territory
      final Optional<ProScoring.Scored<Territory>> safest =
          ProScoring.lowestScoring(
              unitMoveMap.get(u),
              t -> strengthDifferenceWithoutMovedUnits(moveMap.get(t), alreadyMovedUnits));
      if (safest.isPresent()) {
        final Territory minTerritory = safest.get().item();
        ProLogger.debug(
            u.getType().getName()
                + " moved to safest territory at "
                + minTerritory.getName()
                + " with strengthDifference="
                + safest.get().score());
        final List<Unit> unitsToAdd = ProTransportUtils.getUnitsToAdd(proData, u, moveMap);
        moveMap.get(minTerritory).addUnits(unitsToAdd);
        addedUnits.addAll(unitsToAdd);
      }
    }
    unitMoveMap.keySet().removeAll(addedUnits);
  }

  private void moveAirUnits() {
    final Map<Territory, ProTerritory> moveMap =
        territoryManager.getDefendOptions().getTerritoryMap();
    final Map<Unit, Set<Territory>> unitMoveMap =
        territoryManager.getDefendOptions().getUnitMoveMap();

    ProLogger.info("Move air units");

    // Get list of territories that can't be held
    final List<Territory> territoriesThatCantBeHeld = territoryManager.getCantHoldTerritories();

    // Move air units to safe territory with most attack options
    for (final Iterator<Unit> it = unitMoveMap.keySet().iterator(); it.hasNext(); ) {
      final Unit u = it.next();
      if (Matches.unitIsNotAir().test(u)) {
        continue;
      }
      double maxAirValue = 0;
      Territory maxTerritory = null;
      for (final Territory t : unitMoveMap.get(u)) {
        final ProTerritory proTerritory = moveMap.get(t);
        if (!proTerritory.isCanHold()) {
          continue;
        }
        if (t.isWater()
            && !ProTransportUtils.validateCarrierCapacity(
                player, t, proTerritory.getAllDefendersForCarrierCalcs(data, player), u)) {
          ProLogger.trace(t + " already at MAX carrier capacity");
          continue;
        }

        // Check to see if the territory is safe
        final Collection<Unit> defendingUnits = proTerritory.getAllDefenders();
        defendingUnits.add(u);
        proTerritory.setBattleResultIfNull(
            () -> calc.calculateBattleResults(proData, proTerritory, defendingUnits));
        final ProBattleResult result = proTerritory.getBattleResult();
        ProLogger.trace(
            String.format(
                "%s, TUVSwing=%s, win%%=%s, defendingUnits=%s, enemyAttackers=%s",
                t,
                result.getTuvSwing(),
                result.getWinPercentage(),
                defendingUnits,
                proTerritory.getMaxEnemyUnits()));
        if (result.getWinPercentage() >= proData.getMinWinPercentage()
            || result.getTuvSwing() > 0) {
          proTerritory.setCanHold(false);
          continue;
        }

        // Determine if territory can be held with owned units
        final List<Unit> myDefenders =
            CollectionUtils.getMatches(defendingUnits, Matches.unitIsOwnedBy(player));
        final ProBattleResult result2 =
            calc.calculateBattleResults(proData, proTerritory, myDefenders);
        final boolean cantHoldWithoutAllies =
            result2.getWinPercentage() >= proData.getMinWinPercentage()
                || result2.getTuvSwing() > 0;

        // Find number of potential attack options next turn
        final int range = u.getMaxMovementAllowed();
        final Predicate<Territory> canMoveAirUnits =
            ProMatches.territoryCanMoveAirUnits(data, player, true);
        final Set<Territory> possibleAttackTerritories =
            data.getMap().getNeighbors(t, range / 2, canMoveAirUnits);
        final int numEnemyAttackTerritories =
            CollectionUtils.countMatches(
                possibleAttackTerritories,
                ProMatches.territoryIsEnemyNotPassiveNeutralLand(player));
        final int numLandAttackTerritories =
            CollectionUtils.countMatches(
                possibleAttackTerritories,
                ProMatches.territoryIsEnemyOrCantBeHeldAndIsAdjacentToMyLandUnits(
                    player, territoriesThatCantBeHeld));
        final int numSeaAttackTerritories =
            CollectionUtils.countMatches(
                possibleAttackTerritories,
                Matches.territoryHasEnemySeaUnits(player)
                    .and(
                        Matches.territoryHasUnitsThatMatch(
                            Matches.unitHasSubBattleAbilities().negate())));
        final Set<Territory> possibleMoveTerritories =
            data.getMap()
                .getNeighbors(t, range, ProMatches.territoryCanMoveAirUnits(data, player, true));
        final int numNearbyEnemyTerritories =
            CollectionUtils.countMatches(
                possibleMoveTerritories, ProMatches.territoryIsEnemyNotPassiveNeutralLand(player));

        // Check if number of attack territories and value are max
        final double airValue =
            ProScoring.airLandingValue(
                numSeaAttackTerritories,
                numLandAttackTerritories,
                numEnemyAttackTerritories,
                numNearbyEnemyTerritories,
                cantHoldWithoutAllies,
                ProMatches.territoryHasInfraFactoryAndIsLand().test(t),
                proTerritory.getAllDefenders().stream()
                    .anyMatch(ProMatches.unitIsOwnedCarrier(player)));
        if (airValue > maxAirValue) {
          maxAirValue = airValue;
          maxTerritory = t;
        }
        ProLogger.trace(
            String.format(
                "Safe territory: %s, airValue=%s, numLandAttackOptions=%s, "
                    + "numSeaAttackTerritories=%s, numEnemyAttackTerritories=%s",
                t,
                airValue,
                numLandAttackTerritories,
                numSeaAttackTerritories,
                numEnemyAttackTerritories));
      }
      if (maxTerritory != null) {
        ProLogger.debug(
            u.getType().getName()
                + " added to safe territory with most attack options "
                + maxTerritory
                + ", maxAirValue="
                + maxAirValue);
        moveMap.get(maxTerritory).addUnit(u);
        moveMap.get(maxTerritory).setBattleResult(null);
        it.remove();
      }
    }

    // Move air units to safest territory
    for (final Iterator<Unit> it = unitMoveMap.keySet().iterator(); it.hasNext(); ) {
      final Unit u = it.next();
      if (Matches.unitIsNotAir().test(u)) {
        continue;
      }
      final Optional<ProScoring.Scored<Territory>> safest =
          ProScoring.lowestScoring(
              unitMoveMap.get(u),
              t -> {
                final ProTerritory proTerritory = moveMap.get(t);
                if (t.isWater()
                    && !ProTransportUtils.validateCarrierCapacity(
                        player, t, proTerritory.getAllDefendersForCarrierCalcs(data, player), u)) {
                  ProLogger.trace(t + " already at MAX carrier capacity");
                  return Double.POSITIVE_INFINITY;
                }
                final List<Unit> attackers = proTerritory.getMaxEnemyUnits();
                final Collection<Unit> defenders = proTerritory.getAllDefenders();
                if (proData.isBeta()) {
                  final double gainWithout = findEnemyGain(proTerritory, defenders);
                  defenders.add(u);
                  final double addedGain = findEnemyGain(proTerritory, defenders) - gainWithout;
                  ProLogger.trace("Unsafe territory: " + t + ", enemy gains " + addedGain);
                  return addedGain;
                }
                defenders.add(u);
                final double strengthDifference =
                    ProBattleUtils.estimateStrengthDifference(t, attackers, defenders);
                ProLogger.trace(
                    "Unsafe territory: " + t + " with strengthDifference=" + strengthDifference);
                return strengthDifference;
              });
      if (safest.isPresent()) {
        final Territory minTerritory = safest.get().item();
        ProLogger.debug(
            String.format(
                "%s added to safest territory at %s with score=%s",
                u.getType().getName(), minTerritory, safest.get().score()));
        moveMap.get(minTerritory).addUnit(u);
        it.remove();
      }
    }
  }

  /** How far enemies out-strengthen a territory once units moving elsewhere have left it. */
  private static double strengthDifferenceWithoutMovedUnits(
      final ProTerritory proTerritory, final List<Unit> alreadyMovedUnits) {
    final List<Unit> defenders = proTerritory.getMaxDefenders();
    defenders.removeAll(alreadyMovedUnits);
    defenders.addAll(proTerritory.getUnits());
    return ProBattleUtils.estimateStrengthDifference(
        proTerritory.getTerritory(), proTerritory.getMaxEnemyUnits(), defenders);
  }

  // If carrier has dependent allied fighters then move them too
  private void moveAlliedCarriedFighters(Unit u, ProTerritory to) {
    if (Matches.unitIsCarrier().test(u)) {
      final Territory unitTerritory = unitTerritoryMap.get(u);
      final Map<Unit, Collection<Unit>> carrierMustMoveWith =
          MoveValidator.carrierMustMoveWith(unitTerritory, player);
      Optional.ofNullable(carrierMustMoveWith.get(u))
          .ifPresent(fighters -> to.getTempUnits().addAll(fighters));
    }
  }

  private Map<Territory, ProTerritory> moveInfraUnits(
      final boolean isCombatMove,
      final Map<Territory, ProTerritory> initialFactoryMoveMap,
      final Map<Unit, Set<Territory>> infraUnitMoveMap) {
    ProLogger.info("Determine where to move infra units");

    Map<Territory, ProTerritory> moveMap = territoryManager.getDefendOptions().getTerritoryMap();

    // Move factory units
    Map<Territory, ProTerritory> factoryMoveMap = initialFactoryMoveMap;
    if (factoryMoveMap == null) {
      ProLogger.debug("Creating factory move map");
      factoryMoveMap = buildFactoryMoveMap(moveMap, infraUnitMoveMap);
    } else {
      ProLogger.debug("Using stored factory move map");

      // Transfer stored factory moves to move map
      for (final Territory t : factoryMoveMap.keySet()) {
        final ProTerritory destination = moveMap.get(t);
        // The plan counted on winning battles, so its destination may still be in enemy hands
        if (destination != null) {
          destination.addUnits(factoryMoveMap.get(t).getUnits());
        }
      }
    }

    ProLogger.debug("Move infra AA units");

    final MoveValidator moveValidator = new MoveValidator(data, !isCombatMove);
    // Move AA units
    for (final Iterator<Unit> it = infraUnitMoveMap.keySet().iterator(); it.hasNext(); ) {
      final Unit u = it.next();
      final Territory currentTerritory = unitTerritoryMap.get(u);

      // Only check AA units whose territory can't be held and don't have factories
      if (Matches.unitIsAaForAnything().test(u)
          && !moveMap.get(currentTerritory).isCanHold()
          && !ProMatches.territoryHasInfraFactoryAndIsLand().test(currentTerritory)) {
        Territory maxValueTerritory = null;
        double maxValue = 0;
        final Predicate<Territory> canMoveThrough =
            ProMatches.territoryCanMoveLandUnitsThrough(
                player, u, currentTerritory, isCombatMove, List.of());
        for (final Territory t : infraUnitMoveMap.get(u)) {
          final ProTerritory proTerritory = moveMap.get(t);
          if (!proTerritory.isCanHold()) {
            continue;
          }

          // Consider max stack of 1 AA in classic
          final Route r =
              data.getMap()
                  .getRouteForUnitOrElseThrow(currentTerritory, t, canMoveThrough, u, player);
          final MoveValidationResult result =
              moveValidator.validateMove(new MoveDescription(List.of(u), r), player);
          if (!result.isMoveValid()) {
            continue;
          }

          // Find value and try to move to territory that doesn't already have AA
          final Stream<Unit> units =
              combinedStream(proTerritory.getCantMoveUnits(), proTerritory.getUnits());
          final boolean hasAa = units.anyMatch(Matches.unitIsAaForAnything());
          double value = proTerritory.getValue();
          if (hasAa) {
            value *= 0.01;
          }
          ProLogger.trace(t.getName() + " has value=" + value);
          if (value > maxValue) {
            maxValue = value;
            maxValueTerritory = t;
          }
        }
        if (maxValueTerritory != null) {
          ProLogger.debug(
              u.getType().getName()
                  + " moved to "
                  + maxValueTerritory.getName()
                  + " with value="
                  + maxValue);
          moveMap.get(maxValueTerritory).addUnit(u);
          it.remove();
        }
      }
    }

    moveConsumablesToFactories(isCombatMove, infraUnitMoveMap, moveMap, moveValidator);
    return factoryMoveMap;
  }

  private Map<Territory, ProTerritory> buildFactoryMoveMap(
      final Map<Territory, ProTerritory> moveMap,
      final Map<Unit, Set<Territory>> infraUnitMoveMap) {
    final Map<Territory, ProTerritory> factoryMoveMap = new HashMap<>();
    for (final Iterator<Unit> it = infraUnitMoveMap.keySet().iterator(); it.hasNext(); ) {
      final Unit u = it.next();
      // Only check factory units
      if (!Matches.unitCanProduceUnits().test(u)) {
        continue;
      }

      Territory maxValueTerritory = null;
      double maxValue = 0;
      for (final Territory t : infraUnitMoveMap.get(u)) {
        final ProTerritory proTerritory = moveMap.get(t);
        if (!checkCanHold(proTerritory)) {
          continue;
        }

        // Find value by checking if territory is not conquered and doesn't already have a
        // factory
        final int production = TerritoryAttachment.getProduction(t);
        double value = 0.1 * proTerritory.getValue();
        if (ProMatches.territoryIsNotConqueredOwnedLand(player).test(t)
            && combinedStream(proTerritory.getCantMoveUnits(), proTerritory.getUnits())
                .noneMatch(Matches.unitCanProduceUnitsAndIsInfrastructure())) {
          value = proTerritory.getValue() * production + 0.01 * production;
        }
        ProLogger.trace(
            String.format(
                "%s has value=%s, strategicValue=%s, production=%s",
                t.getName(), value, proTerritory.getValue(), production));
        if (value > maxValue) {
          maxValue = value;
          maxValueTerritory = t;
        }
      }
      if (maxValueTerritory != null) {
        ProLogger.debug(
            String.format(
                "%s moved to %s with value=%s",
                u.getType().getName(), maxValueTerritory.getName(), maxValue));
        moveMap.get(maxValueTerritory).addUnit(u);
        proData.getProTerritory(factoryMoveMap, maxValueTerritory).addUnit(u);
        it.remove();
      }
    }
    return factoryMoveMap;
  }

  private boolean checkCanHold(ProTerritory proTerritory) {
    if (!proTerritory.isCanHold()) {
      return false;
    }

    // Check if territory is safe after all current moves
    proTerritory.setBattleResultIfNull(() -> calc.calculateBattleResults(proData, proTerritory));
    final ProBattleResult result = proTerritory.getBattleResult();
    if (result.getWinPercentage() >= proData.getMinWinPercentage() || result.getTuvSwing() > 0) {
      proTerritory.setCanHold(false);
      return false;
    }
    return true;
  }

  private void moveConsumablesToFactories(
      final boolean isCombatMove,
      final Map<Unit, Set<Territory>> infraUnitMoveMap,
      final Map<Territory, ProTerritory> moveMap,
      final MoveValidator validator) {
    // First, determine which unit types can be consumed during purchase phase.
    Set<UnitType> consumables = new HashSet<>();
    for (ProPurchaseOption option : proData.getPurchaseOptions().getAllOptions()) {
      // Skip construction purchase options, since these can be placed without factory.
      if (option.isConsumesUnits() && !option.isConstruction()) {
        consumables.addAll(option.getUnitType().getUnitAttachment().getConsumesUnits().keySet());
      }
    }

    if (consumables.isEmpty()) {
      return;
    }
    ProLogger.debug("Move consumable units to factories");

    Predicate<Territory> desiredDestination =
        ProMatches.territoryHasInfraFactoryAndIsLand()
            .and(Matches.isTerritoryOwnedBy(player))
            .and(t -> canHold(moveMap, t));

    for (final Iterator<Unit> it = infraUnitMoveMap.keySet().iterator(); it.hasNext(); ) {
      final Unit u = it.next();
      // Skip non-consumable units and non-land units (for now).
      if (!consumables.contains(u.getType()) || !Matches.unitIsLand().test(u)) {
        continue;
      }

      Predicate<Route> validateMove =
          r -> {
            if (r == null || !r.hasSteps()) {
              return false;
            }
            return validator.validateMove(new MoveDescription(List.of(u), r), player).isMoveValid();
          };
      Territory from = unitTerritoryMap.get(u);
      Predicate<Territory> canMoveThrough =
          ProMatches.territoryCanMoveLandUnitsThrough(player, u, from, isCombatMove, List.of());
      Territory to =
          findDestinationOrSafeTerritoryOnTheWay(
                  u, infraUnitMoveMap.get(u), validateMove, canMoveThrough, desiredDestination)
              .orElse(null);
      if (to != null) {
        if (!to.equals(from)) {
          ProLogger.debug(
              String.format(
                  "Consumable %s moved from %s to %s",
                  u.getType().getName(), from.getName(), to.getName()));
        }
        moveMap.get(to).addUnit(u);
        it.remove();
      }
    }
  }

  private Optional<Territory> findDestinationOrSafeTerritoryOnTheWay(
      Unit unit,
      Collection<Territory> possibleMoves,
      Predicate<Route> validateMove,
      Predicate<Territory> canMoveThrough,
      Predicate<Territory> finalDestinationTest) {
    Territory from = unitTerritoryMap.get(unit);
    if (finalDestinationTest.test(from)) {
      // Already at a desired destination, no need to move.
      return Optional.of(from);
    }
    for (final Territory t : CollectionUtils.getMatches(possibleMoves, finalDestinationTest)) {
      Route r = data.getMap().getRouteForUnitOrElseThrow(from, t, canMoveThrough, unit, player);
      if (validateMove.test(r)) {
        // Found a reachable destination. Return directly.
        return Optional.of(t);
      }
    }

    Map<Territory, ProTerritory> moveMap = territoryManager.getDefendOptions().getTerritoryMap();
    // No destination can be reached directly. Consider multi-turn moves. Move to a territory that
    // can be held on a path to a final destination.
    MutableObject<Territory> destination = new MutableObject<>();
    BreadthFirstSearch bfs = new BreadthFirstSearch(from, canMoveThrough);
    bfs.traverse(
        (t, distance) -> {
          // If it's a desired final destination, see if we can move towards it.
          if (finalDestinationTest.test(t)) {
            final Optional<Route> optionalRoute =
                data.getMap().getRouteForUnit(from, t, canMoveThrough, unit, player);
            if (optionalRoute.isPresent()) {
              Route route = optionalRoute.get();
              while (route.hasSteps()) {
                final ProTerritory proDestination =
                    proData.getProTerritory(moveMap, route.getEnd());
                if (proDestination.isCanHold() && validateMove.test(route)) {
                  destination.setValue(route.getEnd());
                  // End the search.
                  return false;
                }
                route = new Route(from, route.getMiddleSteps());
              }
            }
          }
          return true;
        });
    // If nothing chosen and we can't hold the current territory, try to move somewhere safe.
    if (destination.getValue() == null && !moveMap.get(from).isCanHold()) {
      possibleMoves.stream()
          .filter(t -> canHold(moveMap, t))
          .findAny()
          .ifPresent(destination::setValue);
    }
    return Optional.ofNullable(destination.getValue());
  }

  private boolean canHold(Map<Territory, ProTerritory> moveMap, Territory t) {
    // Note: moveMap.get(t) may be null if none of our units can get there this turn,
    // but this function is used in BFS that looks at potential paths over many moves.
    ProTerritory proTerritory = moveMap.get(t);
    return proTerritory != null && proTerritory.isCanHold();
  }

  private Stream<Unit> combinedStream(Collection<Unit> units1, Collection<Unit> units2) {
    return Stream.concat(units1.stream(), units2.stream());
  }

  private void logAttackMoves(final List<ProTerritory> prioritizedTerritories) {
    final Map<Territory, ProTerritory> moveMap =
        territoryManager.getDefendOptions().getTerritoryMap();

    // Print prioritization
    ProLogger.debug("Prioritized territories:");
    for (final ProTerritory attackTerritoryData : prioritizedTerritories) {
      ProLogger.trace(
          "  "
              + attackTerritoryData.getValue()
              + "  "
              + attackTerritoryData.getTerritory().getName());
    }

    // Print enemy territories with enemy units vs my units
    ProLogger.debug("Territories that can be attacked:");
    int count = 0;
    for (final Territory t : moveMap.keySet()) {
      final ProTerritory proTerritory = moveMap.get(t);
      count++;
      ProLogger.trace(count + ". ---" + t.getName());
      final Set<Unit> combinedUnits = new HashSet<>(proTerritory.getMaxUnits());
      combinedUnits.addAll(proTerritory.getMaxAmphibUnits());
      combinedUnits.addAll(proTerritory.getCantMoveUnits());
      ProLogger.traceUnitCounts("  --- My max units ---", combinedUnits);
      ProLogger.traceUnitCounts("  --- My max amphib units ---", proTerritory.getMaxAmphibUnits());
      ProLogger.traceUnitCounts("  --- My actual units ---", proTerritory.getUnits());
      ProLogger.traceUnitCounts("  --- Enemy units ---", proTerritory.getMaxEnemyUnits());
      ProLogger.traceUnitCounts(
          "  --- Enemy bombard units ---", proTerritory.getMaxEnemyBombardUnits());
    }
  }
}
