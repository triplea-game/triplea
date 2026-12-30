package games.strategy.triplea.ai.pro;

import static games.strategy.triplea.ai.pro.util.ProUtils.summarizeUnits;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GameMap;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.Constants;
import games.strategy.triplea.Properties;
import games.strategy.triplea.UnitUtils;
import games.strategy.triplea.ai.AbstractAi;
import games.strategy.triplea.ai.pro.data.ProBattleResult;
import games.strategy.triplea.ai.pro.data.ProOtherMoveOptions;
import games.strategy.triplea.ai.pro.data.ProPlaceTerritory;
import games.strategy.triplea.ai.pro.data.ProPurchaseOption;
import games.strategy.triplea.ai.pro.data.ProPurchaseOptionMap;
import games.strategy.triplea.ai.pro.data.ProPurchaseTerritory;
import games.strategy.triplea.ai.pro.data.ProResourceTracker;
import games.strategy.triplea.ai.pro.data.ProTerritory;
import games.strategy.triplea.ai.pro.data.ProTerritoryManager;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProBattleUtils;
import games.strategy.triplea.ai.pro.util.ProCaptureChainUtils;
import games.strategy.triplea.ai.pro.util.ProClockUtils;
import games.strategy.triplea.ai.pro.util.ProMatches;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.ai.pro.util.ProPurchaseUtils;
import games.strategy.triplea.ai.pro.util.ProPurchaseValidationUtils;
import games.strategy.triplea.ai.pro.util.ProTerritoryValueUtils;
import games.strategy.triplea.ai.pro.util.ProTransportUtils;
import games.strategy.triplea.ai.pro.util.ProUtils;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.attachments.UnitAttachment;
import games.strategy.triplea.attachments.UnitSupportAttachment;
import games.strategy.triplea.delegate.AbstractEndTurnDelegate;
import games.strategy.triplea.delegate.EndTurnDelegate;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.data.PlaceableUnits;
import games.strategy.triplea.delegate.move.validation.AirMovementValidator;
import games.strategy.triplea.delegate.remote.IAbstractPlaceDelegate;
import games.strategy.triplea.delegate.remote.IPurchaseDelegate;
import games.strategy.triplea.util.TuvUtils;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.triplea.java.collections.CollectionUtils;
import org.triplea.java.collections.IntegerMap;

/** Pro purchase AI. */
class ProPurchaseAi {

  // Land distance assumed for units that must cross the sea before they fight.
  private static final int OVERSEAS_DISTANCE = 10;
  // Rounds the kill-strike clocks look ahead.
  private static final int CLOCK_HORIZON = 10;
  // A shorter enemy clock on my capital than mine on theirs forces its defence only up to this.
  private static final int COOKED_HORIZON = 4;
  // Turns of sailing within which a fleet can fight for my capital's waters.
  private static final int NAVAL_RACE_TURNS = 3;
  // Enemy land units at most this many territories from my capital, by land, make a land front.
  private static final int LAND_FRONT_DISTANCE = 3;
  // Fighters a player with a land front wants for its trades; it never buys more for them.
  private static final int TRADE_FIGHTERS = 1;
  // Units an attack-support unit must be left to accompany, so that stacks stay mostly fodder.
  private static final int MIN_SUPPORTED_STACK = 4;

  // A new factory must serve an army that takes the full ones at least this many turns to replace.
  private static final int TURNS_TO_REPLACE_AN_ARMY = 2;

  private final ProOddsCalculator calc;
  private final ProData proData;
  private GameData data;
  private GameState startOfTurnData; // Used to count current units on map for maxBuiltPerPlayer
  private GamePlayer player;
  private ProResourceTracker resourceTracker;
  private ProTerritoryManager territoryManager;
  private final ProCaptureChainUtils.Cache chains = new ProCaptureChainUtils.Cache();
  private boolean isBid = false;

  ProPurchaseAi(final AbstractProAi ai) {
    this.calc = ai.getCalc();
    this.proData = ai.getProData();
  }

  void repair(
      final int initialPusRemaining,
      final IPurchaseDelegate purchaseDelegate,
      final GameData data,
      final GamePlayer player) {
    ProLogger.info("Repairing factories with PUsRemaining=" + initialPusRemaining);

    // Current data at the start of combat move
    this.data = data;
    this.player = player;
    final Predicate<Unit> ourFactories =
        Matches.unitIsOwnedBy(player)
            .and(Matches.unitCanProduceUnits())
            .and(Matches.unitIsInfrastructure());
    final List<Territory> rfactories =
        CollectionUtils.getMatches(
            data.getMap().getTerritories(),
            ProMatches.territoryHasFactoryAndIsNotConqueredOwnedLand(player));
    if (player.getRepairFrontier() != null
        && Properties.getDamageFromBombingDoneToUnitsInsteadOfTerritories(data.getProperties())) {
      ProLogger.debug("Factories can be damaged");
      final Map<Unit, Territory> unitsThatCanProduceNeedingRepair = new HashMap<>();
      for (final Territory fixTerr : rfactories) {
        if (!Matches.territoryIsOwnedAndHasOwnedUnitMatching(
                player, Matches.unitCanProduceUnitsAndCanBeDamaged())
            .test(fixTerr)) {
          continue;
        }
        final Optional<Unit> optionalFactoryNeedingRepair =
            UnitUtils.getBiggestProducer(
                CollectionUtils.getMatches(fixTerr.getUnits(), ourFactories),
                fixTerr,
                player,
                false);
        if (optionalFactoryNeedingRepair.isPresent()
            && Matches.unitHasTakenSomeBombingUnitDamage()
                .test(optionalFactoryNeedingRepair.get())) {
          unitsThatCanProduceNeedingRepair.put(optionalFactoryNeedingRepair.get(), fixTerr);
        }
      }
      ProLogger.debug("Factories that need repaired: " + unitsThatCanProduceNeedingRepair);
      for (final var repairRule : player.getRepairFrontier().getRules()) {
        for (final Unit fixUnit : unitsThatCanProduceNeedingRepair.keySet()) {
          if (fixUnit == null || !fixUnit.getType().equals(repairRule.getAnyResultKey())) {
            continue;
          }
          if (!Matches.territoryIsOwnedAndHasOwnedUnitMatching(
                  player, Matches.unitCanProduceUnitsAndCanBeDamaged())
              .test(unitsThatCanProduceNeedingRepair.get(fixUnit))) {
            continue;
          }
          final int damage = fixUnit.getUnitDamage();
          // The delegate refuses a repair the player can't pay for, so ask for less until it
          // accepts.
          for (int repairs =
                  Math.ceilDiv(damage, repairRule.getResults().getInt(fixUnit.getType()));
              repairs > 0;
              repairs--) {
            final IntegerMap<RepairRule> repairMap = new IntegerMap<>();
            repairMap.add(repairRule, repairs);
            if (purchaseDelegate.purchaseRepair(Map.of(fixUnit, repairMap)) == null) {
              ProLogger.debug(
                  String.format(
                      "Repaired factory=%s, damage=%s, repairs=%s, repairRule=%s",
                      fixUnit, damage, repairs, repairRule));
              break;
            }
          }
        }
      }
    }
  }

  /**
   * Default settings for bidding: 1) Limit one bid unit in a territory or sea zone (until set in
   * all territories then 2, etc.). 2) The nation placing a unit in a territory or sea zone must
   * have started with a unit in said territory or sea zone prior to placing the bid.
   *
   * <p>{@code preset} units (from {@link ProBidPlanner}) are bought first; these settings spend
   * what's left.
   */
  Map<Territory, ProPurchaseTerritory> bid(
      final int pus,
      final IPurchaseDelegate purchaseDelegate,
      final GameState startOfTurnData,
      final List<ProBidPlanner.Placement> preset) {
    // Current data fields
    setGameDataAndPlayerFromProData();
    this.startOfTurnData = startOfTurnData;
    resourceTracker = new ProResourceTracker(pus, data);
    territoryManager = new ProTerritoryManager(calc, proData);
    isBid = true;
    final ProPurchaseOptionMap purchaseOptions = proData.getPurchaseOptions();

    ProLogger.info("Starting bid phase with resources: " + resourceTracker);
    if (!player.getUnits().isEmpty()) {
      ProLogger.info("Starting bid phase with unplaced units=" + player.getUnits());
    }

    // Find all purchase/place territories
    final Map<Territory, ProPurchaseTerritory> purchaseTerritories =
        ProPurchaseUtils.findBidTerritories(proData, player);
    for (final ProBidPlanner.Placement p : preset) {
      final ProPurchaseTerritory ppt = purchaseTerritories.get(p.territory());
      final ProPurchaseOption option =
          purchaseOptions.getAllOptions().stream()
              .filter(o -> o.getUnitType().equals(p.unitType()) && o.getQuantity() == 1)
              .findFirst()
              .orElse(null);
      if (ppt == null || option == null || !resourceTracker.hasEnough(option)) {
        ProLogger.warn("Bid: can't buy " + p);
        continue;
      }
      resourceTracker.purchase(option);
      addUnitsToPlace(ppt.getCanPlaceTerritories().getFirst(), option.createTempUnits());
      ppt.setUnitProduction(ppt.getUnitProduction() + 1);
    }

    int previousNumUnits = 0;
    while (true) {
      // Determine max enemy attack units and current allied defenders
      territoryManager.populateEnemyAttackOptions(
          new ArrayList<>(), new ArrayList<>(purchaseTerritories.keySet()));
      findDefendersInPlaceTerritories(purchaseTerritories);

      // Prioritize land territories that need defended and purchase additional defenders
      final List<ProPlaceTerritory> needToDefendLandTerritories =
          prioritizeTerritoriesToDefend(purchaseTerritories, true);
      purchaseDefenders(
          purchaseTerritories,
          needToDefendLandTerritories,
          purchaseOptions.getLandFodderOptions(),
          purchaseOptions.getLandZeroMoveOptions(),
          purchaseOptions.getAirOptions(),
          true);

      findStrategicValues(purchaseTerritories);

      // Prioritize land place options purchase AA then land units
      final List<ProPlaceTerritory> prioritizedLandTerritories =
          prioritizeLandTerritories(purchaseTerritories);
      purchaseAaUnits(
          purchaseTerritories, prioritizedLandTerritories, purchaseOptions.getAaOptions());
      purchaseLandUnits(purchaseTerritories, prioritizedLandTerritories, purchaseOptions);

      // Prioritize sea territories that need defended and purchase additional defenders
      final List<ProPlaceTerritory> needToDefendSeaTerritories =
          prioritizeTerritoriesToDefend(purchaseTerritories, false);
      purchaseDefenders(
          purchaseTerritories,
          needToDefendSeaTerritories,
          purchaseOptions.getSeaDefenseOptions(),
          List.of(),
          purchaseOptions.getAirOptions(),
          false);

      // Prioritize sea place options and purchase units
      final List<ProPlaceTerritory> prioritizedSeaTerritories =
          prioritizeSeaTerritories(purchaseTerritories);
      purchaseSeaAndAmphibUnits(purchaseTerritories, prioritizedSeaTerritories, purchaseOptions);

      // Try to use any remaining PUs on high value units
      purchaseUnitsWithRemainingProduction(
          purchaseTerritories, purchaseOptions.getLandOptions(), purchaseOptions.getAirOptions());
      upgradeUnitsWithRemainingPUs(
          purchaseTerritories, purchaseOptions, purchaseOptions.getAirOptions(), List.of());

      // Check if no remaining PUs or no unit built this iteration
      final int numUnits =
          purchaseTerritories.values().stream()
              .map(ProPurchaseTerritory::getCanPlaceTerritories)
              .map(List::getFirst)
              .map(ProPlaceTerritory::getPlaceUnits)
              .mapToInt(List::size)
              .sum();
      if (resourceTracker.isEmpty() || numUnits == previousNumUnits) {
        break;
      }
      previousNumUnits = numUnits;
      ProPurchaseUtils.incrementUnitProductionForBidTerritories(purchaseTerritories);
    }

    // Determine final count of each production rule
    final IntegerMap<ProductionRule> purchaseMap =
        populateProductionRuleMap(purchaseTerritories, purchaseOptions);

    // Purchase units
    final String error = purchaseDelegate.purchase(purchaseMap);
    if (error != null) {
      ProLogger.warn("Purchase error: " + error);
    }

    territoryManager = null;
    return purchaseTerritories;
  }

  /**
   * Units still held from earlier turns (maps where unplaced units live, eg v3) take production
   * slots at Place, so take those slots out of the purchase plan, largest factories first. Sea
   * units only use factories next to a sea zone. Otherwise the purchase buys a full load and the
   * overflow stays held turn after turn.
   */
  private void reserveProductionForHeldUnits(
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories) {
    final List<Unit> held = player.getMatches(Matches.unitIsNotConstruction());
    if (held.isEmpty()) {
      return;
    }
    final int sea = CollectionUtils.countMatches(held, Matches.unitIsSea());
    final List<ProPurchaseTerritory> byProduction = new ArrayList<>(purchaseTerritories.values());
    byProduction.sort(Comparator.comparingInt(ProPurchaseTerritory::getUnitProduction).reversed());
    final List<ProPurchaseTerritory> seaFactories =
        CollectionUtils.getMatches(
            byProduction,
            ppt -> ppt.getCanPlaceTerritories().stream().anyMatch(p -> p.getTerritory().isWater()));
    final Map<ProPurchaseTerritory, Integer> reserve = new HashMap<>();
    reserveSlots(seaFactories, sea, reserve);
    reserveSlots(byProduction, held.size() - sea, reserve);
    if (reserve.isEmpty()) {
      return;
    }
    reserve.forEach((ppt, n) -> ppt.setUnitProduction(ppt.getUnitProduction() - n));
    ProLogger.info("Reserved production for held units " + held + ": " + reserve);
  }

  /**
   * Buys the cheapest defence at the capital when the enemies' kill-strike clock on it reads 2 or
   * less, or beats my own fastest clock on an enemy capital and reads at most {@link
   * #COOKED_HORIZON}: enough that no round before my strike (between 2 and {@link #COOKED_HORIZON}
   * rounds out) is a kill, assuming the best defensive buy there on every later turn. Returns false
   * if I don't hold a capital to buy for, or it still needs more than could be bought.
   */
  private boolean purchaseCapitalDefenceIfCooked(
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final ProPurchaseOptionMap purchaseOptions) {
    final Territory capital = proData.getMyCapital();
    if (capital == null || !capital.isOwnedBy(player)) {
      return false;
    }
    final ProPurchaseTerritory ppt = purchaseTerritories.get(capital);
    if (ppt == null) {
      return false;
    }
    final ProPlaceTerritory place =
        ppt.getCanPlaceTerritories().stream()
            .filter(p -> p.getTerritory().equals(capital))
            .findFirst()
            .orElse(null);
    if (place == null) {
      return false;
    }
    final List<GamePlayer> enemies = ProUtils.getEnemyPlayers(player);
    final int theirClock = ProClockUtils.timeToKill(data, enemies, capital, false, CLOCK_HORIZON);
    if (theirClock > COOKED_HORIZON) {
      return true;
    }
    final List<GamePlayer> alliance = new ArrayList<>(ProUtils.getAlliedPlayersInTurnOrder(player));
    if (!alliance.contains(player)) {
      alliance.add(player);
    }
    int myClock = ProClockUtils.NONE;
    for (final Territory enemyCapital : ProUtils.getLiveEnemyCapitals(data, player)) {
      myClock =
          Math.min(
              myClock, ProClockUtils.timeToKill(data, alliance, enemyCapital, true, CLOCK_HORIZON));
    }
    if (theirClock > 2 && theirClock >= myClock) {
      return true;
    }
    final int rounds = Math.max(2, Math.min(myClock, COOKED_HORIZON));
    double deficit = ProClockUtils.defenceDeficit(data, enemies, capital, rounds);
    for (final Unit u : place.getPlaceUnits()) {
      deficit -=
          2.0 * u.getUnitAttachment().getHitPoints() + u.getUnitAttachment().getDefense(player);
    }
    if (deficit <= 0) {
      return true;
    }
    final Optional<ProPurchaseOption> best =
        findCheapestDefence(ppt, purchaseTerritories, purchaseOptions);
    if (best.isEmpty()) {
      return false;
    }
    final double strength = 2.0 * best.get().getHitPoints() + best.get().getDefense();
    int bought = 0;
    while (deficit > 0
        && best.equals(findCheapestDefence(ppt, purchaseTerritories, purchaseOptions))) {
      resourceTracker.purchase(best.get());
      addUnitsToPlace(place, best.get().createTempUnits());
      bought += best.get().getQuantity();
      deficit -= strength;
    }
    ProLogger.info(
        String.format(
            "%s capital clock %d (mine %d): bought %d %s to defend %s",
            player.getName(),
            theirClock,
            myClock,
            bought,
            best.get().getUnitType().getName(),
            capital.getName()));
    // If that unit can't be bought any more, eg: it reached its build limit, try the next best
    return deficit <= 0 || purchaseCapitalDefenceIfCooked(purchaseTerritories, purchaseOptions);
  }

  /** The land unit with the most defence for its cost that can still be bought and placed there. */
  private Optional<ProPurchaseOption> findCheapestDefence(
      final ProPurchaseTerritory ppt,
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final ProPurchaseOptionMap purchaseOptions) {
    final Territory t = ppt.getTerritory();
    final List<ProPurchaseOption> options =
        ProPurchaseValidationUtils.findPurchaseOptionsForTerritory(
            proData, player, purchaseOptions.getLandOptions(), t, isBid);
    removeInvalidPurchaseOptions(
        options, ppt.getRemainingUnitProduction(), List.of(), purchaseTerritories, 0, t);
    return options.stream()
        .filter(o -> o.getCost() > 0 && o.getDefense() > 0)
        .max(
            Comparator.comparingDouble(
                o -> (2.0 * o.getHitPoints() + o.getDefense()) / o.getCost()));
  }

  /**
   * Buys the cheapest defence at my capital and factories that fall to several enemy armies
   * attacking in turn, capital first, until the chain no longer needs defence or the slots or PUs
   * run out. An army alone doesn't take them, or the ordinary defender purchase has bought for it.
   */
  private void purchaseDefenceAgainstCombinedAttacks(
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final ProPurchaseOptionMap purchaseOptions) {
    final List<ProPlaceTerritory> places = new ArrayList<>();
    for (final ProPurchaseTerritory ppt : purchaseTerritories.values()) {
      final Territory t = ppt.getTerritory();
      if (!t.isWater()
          && (t.equals(proData.getMyCapital())
              || ProMatches.territoryHasInfraFactoryAndIsOwnedLand(player).test(t))) {
        places.add(ppt.getCanPlaceTerritories().getFirst());
      }
    }
    places.sort(
        Comparator.comparing(
                (ProPlaceTerritory p) -> p.getTerritory().equals(proData.getMyCapital()))
            .reversed());
    for (final ProPlaceTerritory place : places) {
      final Territory t = place.getTerritory();
      final ProPurchaseTerritory ppt = purchaseTerritories.get(t);
      final List<Unit> bought = new ArrayList<>();
      while (true) {
        final Optional<ProPurchaseOption> best =
            findCheapestDefence(ppt, purchaseTerritories, purchaseOptions);
        if (best.isEmpty() || !fallsToCombinedAttacks(place)) {
          break;
        }
        final List<Unit> units = best.get().createTempUnits();
        resourceTracker.purchase(best.get());
        addUnitsToPlace(place, units);
        bought.addAll(units);
      }
      if (!bought.isEmpty()) {
        ProLogger.info(
            String.format(
                "%s: bought %s to defend %s against combined attacks",
                player.getName(), ProUtils.summarizeUnits(bought), t.getName()));
      }
    }
  }

  private boolean fallsToCombinedAttacks(final ProPlaceTerritory place) {
    final Territory t = place.getTerritory();
    return ProCaptureChainUtils.needsDefence(
        proData,
        t,
        chains.runAndLog(
            proData,
            calc,
            territoryManager.getEnemyAttackOptions(),
            t,
            defendersIncludingBought(place)));
  }

  /**
   * Buys a player with a land front its fighter for trading territories: it adds its attack to a
   * small attack every turn, and isn't left behind for the counter-attack. Runs after the defence
   * purchases, so it only spends what they left, and only if my capital holds with what they
   * bought. It counts my fighters everywhere, so one out of reach can't make it buy another each
   * turn.
   */
  private void purchaseTradeFighter(
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final List<ProPurchaseOption> airOptions) {
    final Territory capital = proData.getMyCapital();
    final Collection<Territory> front = landFront(data.getMap(), player, capital);
    final List<Unit> myUnits = new ArrayList<>(player.getUnits());
    myUnits.addAll(placedUnits(purchaseTerritories));
    for (final Territory t : data.getMap().getTerritories()) {
      myUnits.addAll(t.getMatches(Matches.unitIsOwnedBy(player)));
    }
    final int fighters = CollectionUtils.countMatches(myUnits, this::isFighter);
    if (front.isEmpty() || fighters >= TRADE_FIGHTERS) {
      return;
    }

    final List<ProPlaceTerritory> notHeld =
        prioritizeTerritoriesToDefend(purchaseTerritories, true);
    final List<ProPlaceTerritory> held = new ArrayList<>();
    for (final ProPurchaseTerritory ppt : purchaseTerritories.values()) {
      final ProPlaceTerritory place = ppt.getCanPlaceTerritories().getFirst();
      if (place.isCanHold() && !notHeld.contains(place) && !fallsToCombinedAttacks(place)) {
        held.add(place);
      }
    }
    if (held.stream().noneMatch(place -> place.getTerritory().equals(capital))) {
      return;
    }

    // Safest first, then the closest to the action
    held.sort(
        Comparator.comparingDouble(
                (ProPlaceTerritory p) -> p.getMinBattleResult().getWinPercentage())
            .thenComparing(
                Comparator.comparingDouble(ProPlaceTerritory::getStrategicValue).reversed()));
    for (final ProPlaceTerritory place : held) {
      final Territory t = place.getTerritory();
      final int flightToFront =
          front.stream()
              .mapToInt(
                  target ->
                      data.getMap()
                          .getDistanceIgnoreEndForCondition(
                              t,
                              target,
                              ProMatches.territoryCanMoveAirUnitsAndNoAa(data, player, true)))
              .filter(distance -> distance > 0)
              .min()
              .orElse(Integer.MAX_VALUE);
      final List<ProPurchaseOption> options =
          ProPurchaseValidationUtils.findPurchaseOptionsForTerritory(
              proData, player, airOptions, t, isBid);
      ProPurchaseValidationUtils.removeInvalidPurchaseOptions(
          proData,
          player,
          startOfTurnData,
          options,
          resourceTracker,
          purchaseTerritories.get(t).getRemainingUnitProduction(),
          List.of(),
          purchaseTerritories,
          0,
          t);
      final Optional<ProPurchaseOption> fighter = bestTradeFighter(options, flightToFront);
      if (fighter.isPresent()) {
        resourceTracker.purchase(fighter.get());
        addUnitsToPlace(place, fighter.get().createTempUnits());
        ProLogger.info(
            String.format(
                "%s: bought %s in %s for land trades",
                player.getName(), fighter.get().getUnitType().getName(), t.getName()));
        return;
      }
    }
  }

  /**
   * Enemy land with units that can walk to {@code capital}, at most {@link #LAND_FRONT_DISTANCE}
   * away. Neutral land is no front and no way through, so the UK has none beside neutral Eire.
   */
  static Collection<Territory> landFront(
      final GameMap map, final GamePlayer player, final Territory capital) {
    final Predicate<Territory> isWarPath =
        ProMatches.territoryCanPotentiallyMoveLandUnits(player)
            .and(t -> !ProUtils.isNeutralLand(t));
    final Predicate<Unit> isMobileEnemy =
        ProMatches.unitIsEnemyAndNotInfa(player)
            .and(Matches.unitIsLand())
            .and(Matches.unitCanMove());
    return CollectionUtils.getMatches(
        map.getNeighbors(capital, LAND_FRONT_DISTANCE, isWarPath),
        Matches.isTerritoryEnemy(player).and(t -> t.anyUnitsMatch(isMobileEnemy)));
  }

  /** The owned counterpart of {@link #withoutBomberLikeAir}, without unarmed planes. */
  private boolean isFighter(final Unit unit) {
    final UnitAttachment attachment = unit.getUnitAttachment();
    return attachment.isAir()
        && attachment.getAttack(player) > 0
        && attachment.getDefense(player) >= attachment.getAttack(player);
  }

  /**
   * The reusable fighter with the most attack per PU that can attack {@code flightToFront}
   * territories away and fly back. Rules that give several units at once don't count.
   */
  static Optional<ProPurchaseOption> bestTradeFighter(
      final List<ProPurchaseOption> airOptions, final int flightToFront) {
    return withoutBomberLikeAir(airOptions).stream()
        .filter(o -> !o.isSingleUse() && o.getQuantity() == 1 && o.getCost() > 0)
        .filter(o -> o.getAttack() > 0 && o.getMovement() / 2 >= flightToFront)
        .max(Comparator.comparingDouble(o -> o.getAttack() / o.getCost()));
  }

  private static void reserveSlots(
      final List<ProPurchaseTerritory> factories,
      final int units,
      final Map<ProPurchaseTerritory, Integer> reserve) {
    int left = units;
    for (final ProPurchaseTerritory ppt : factories) {
      final int free = ppt.getUnitProduction() - reserve.getOrDefault(ppt, 0);
      final int n = Math.min(left, Math.max(0, free));
      if (n > 0) {
        reserve.merge(ppt, n, Integer::sum);
        left -= n;
      }
    }
  }

  private void setGameDataAndPlayerFromProData() {
    data = proData.getData();
    player = proData.getPlayer();
  }

  Map<Territory, ProPurchaseTerritory> purchase(
      final IPurchaseDelegate purchaseDelegate, final GameState startOfTurnData) {
    // Current data fields
    setGameDataAndPlayerFromProData();
    this.startOfTurnData = startOfTurnData;
    resourceTracker = new ProResourceTracker(player);
    final int startingPus = resourceTracker.getRemainingPUs(data);
    territoryManager = new ProTerritoryManager(calc, proData);
    chains.clear();
    isBid = false;
    final ProPurchaseOptionMap purchaseOptions = proData.getPurchaseOptions();

    ProLogger.info("Starting purchase phase with resources: " + resourceTracker);
    if (!player.getUnits().isEmpty()) {
      ProLogger.info("Starting purchase phase with unplaced units=" + player.getUnits());
    }

    // Find all purchase/place territories
    final Map<Territory, ProPurchaseTerritory> purchaseTerritories =
        ProPurchaseUtils.findPurchaseTerritories(proData, player);
    if (proData.isBeta()) {
      reserveProductionForHeldUnits(purchaseTerritories);
    }
    final Set<Territory> placeTerritories =
        new HashSet<>(
            CollectionUtils.getMatches(
                data.getMap().getTerritoriesOwnedBy(player), Matches.territoryIsLand()));
    for (final ProPurchaseTerritory t : purchaseTerritories.values()) {
      for (final ProPlaceTerritory ppt : t.getCanPlaceTerritories()) {
        placeTerritories.add(ppt.getTerritory());
      }
    }

    // Determine max enemy attack units and current allied defenders
    territoryManager.populateEnemyAttackOptions(List.of(), placeTerritories);
    findDefendersInPlaceTerritories(purchaseTerritories);

    // A cooked capital buys first, so other defenders can't spend the PUs its defence needs.
    final boolean capitalBeatsClock =
        proData.isBeta() && purchaseCapitalDefenceIfCooked(purchaseTerritories, purchaseOptions);

    findStrategicValues(purchaseTerritories);

    final Territory capital = proData.getMyCapital();
    if (proData.isBeta()
        && capital != null
        && capital.isOwnedBy(player)
        && !canReachEnemyByLand(Set.of(capital))) {
      // Ships bought now come too late for a landing that is already in reach.
      purchaseCapitalDefenceAgainstLanding(capital, purchaseTerritories, purchaseOptions);
      // An island that depends on its garrison has already lost the sea, so the fleet comes before
      // other garrisons.
      purchaseFleetFirst(capital, purchaseTerritories, purchaseOptions);
      // Troops that wait for transports threaten nobody, so their transports come before other
      // garrisons and more land units.
      if (hasStrandedTroops(capital, purchaseTerritories, 0)) {
        purchaseSeaAndAmphibUnits(
            purchaseTerritories, prioritizeSeaTerritories(purchaseTerritories), purchaseOptions);
      }
    }

    // Prioritize land territories that need defended and purchase additional defenders
    final List<ProPlaceTerritory> needToDefendLandTerritories =
        prioritizeTerritoriesToDefend(purchaseTerritories, true);
    purchaseDefenders(
        purchaseTerritories,
        needToDefendLandTerritories,
        purchaseOptions.getLandFodderOptions(),
        purchaseOptions.getLandZeroMoveOptions(),
        purchaseOptions.getAirOptions(),
        true);
    if (proData.isBeta()) {
      purchaseDefenceAgainstCombinedAttacks(purchaseTerritories, purchaseOptions);
    }

    if (capitalBeatsClock) {
      purchaseTradeFighter(purchaseTerritories, purchaseOptions.getAirOptions());
    }

    // Prioritize land place options purchase AA then land units
    final List<ProPlaceTerritory> prioritizedLandTerritories =
        prioritizeLandTerritories(purchaseTerritories);
    purchaseAaUnits(
        purchaseTerritories, prioritizedLandTerritories, purchaseOptions.getAaOptions());
    purchaseLandUnits(purchaseTerritories, prioritizedLandTerritories, purchaseOptions);

    // Prioritize sea territories that need defended and purchase additional defenders
    final List<ProPlaceTerritory> needToDefendSeaTerritories =
        prioritizeTerritoriesToDefend(purchaseTerritories, false);
    purchaseDefenders(
        purchaseTerritories,
        needToDefendSeaTerritories,
        purchaseOptions.getSeaDefenseOptions(),
        List.of(),
        purchaseOptions.getAirOptions(),
        false);

    // Determine whether to purchase new land factory
    final Map<Territory, ProPurchaseTerritory> factoryPurchaseTerritories = new HashMap<>();
    purchaseFactory(
        factoryPurchaseTerritories,
        purchaseTerritories,
        prioritizedLandTerritories,
        purchaseOptions,
        false);

    // Prioritize sea place options and purchase units
    final List<ProPlaceTerritory> prioritizedSeaTerritories =
        prioritizeSeaTerritories(purchaseTerritories);
    final boolean shouldSaveUpForAFleet =
        purchaseSeaAndAmphibUnits(purchaseTerritories, prioritizedSeaTerritories, purchaseOptions);

    // Try to use any remaining PUs on high value units, except if we need to save up for a fleet.
    // Beta never banks PUs: unspent production goes to fighters instead.
    if (!shouldSaveUpForAFleet || proData.isBeta()) {
      final List<ProPurchaseOption> leftoverAirOptions =
          proData.isBeta()
              ? withoutBomberLikeAir(purchaseOptions.getAirOptions())
              : purchaseOptions.getAirOptions();
      purchaseUnitsWithRemainingProduction(
          purchaseTerritories, purchaseOptions.getLandOptions(), leftoverAirOptions);

      List<UnitType> swappedInSupport = List.of();
      if (proData.isBeta()) {
        // One factory a turn: the one bought before the ships adds slots already
        if (factoryPurchaseTerritories.isEmpty()
            && slotsKeepLimitingTheBuy(purchaseTerritories, startingPus)) {
          purchaseFactory(
              factoryPurchaseTerritories,
              purchaseTerritories,
              landPlaces(purchaseTerritories),
              purchaseOptions,
              true);
        }
        swappedInSupport =
            addAttackSupport(prioritizedLandTerritories, purchaseTerritories, purchaseOptions)
                .stream()
                .toList();
      }

      upgradeUnitsWithRemainingPUs(
          purchaseTerritories, purchaseOptions, leftoverAirOptions, swappedInSupport);

      // Try to purchase land/sea factory with extra PUs
      if (!proData.isBeta()) {
        purchaseFactory(
            factoryPurchaseTerritories,
            purchaseTerritories,
            prioritizedLandTerritories,
            purchaseOptions,
            true);
      }
    }

    // Add factory purchase territory to list
    purchaseTerritories.putAll(factoryPurchaseTerritories);

    // Determine final count of each production rule
    final IntegerMap<ProductionRule> purchaseMap =
        populateProductionRuleMap(purchaseTerritories, purchaseOptions);

    // Purchase units
    final String error = purchaseDelegate.purchase(purchaseMap);
    if (error != null) {
      ProLogger.warn("Purchase error: " + error);
    }

    territoryManager = null;
    return purchaseTerritories;
  }

  /** Air options that defend at least as well as they attack (fighters), dropping bombers. */
  static List<ProPurchaseOption> withoutBomberLikeAir(final List<ProPurchaseOption> airOptions) {
    return airOptions.stream().filter(ppo -> ppo.getDefense() >= ppo.getAttack()).toList();
  }

  /** Buys defenders for a capital that the enemy's next landing would likely take. */
  private void purchaseCapitalDefenceAgainstLanding(
      final Territory capital,
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final ProPurchaseOptionMap purchaseOptions) {
    final ProTerritory attack = territoryManager.getEnemyAttackOptions().getMax(capital);
    if (attack == null || attack.getMaxAmphibUnits().isEmpty()) {
      return;
    }
    final List<ProPlaceTerritory> fallingCapital =
        prioritizeTerritoriesToDefend(purchaseTerritories, true).stream()
            .filter(place -> place.getTerritory().equals(capital))
            .filter(
                place ->
                    place.getMinBattleResult().getWinPercentage()
                        > 100 - proData.getWinPercentage())
            .toList();
    purchaseDefenders(
        purchaseTerritories,
        fallingCapital,
        purchaseOptions.getLandFodderOptions(),
        purchaseOptions.getLandZeroMoveOptions(),
        purchaseOptions.getAirOptions(),
        true);
  }

  /**
   * Buys warships before land units while the capital can only be attacked from the sea, until the
   * fleet and planes near it beat the strongest enemy fleet in reach plus one more build of its
   * owner. An enemy that spends its PUs elsewhere is cheaper to stay ahead of, which leaves more
   * for land units.
   */
  private void purchaseFleetFirst(
      final Territory capital,
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final ProPurchaseOptionMap purchaseOptions) {
    if (resourceTracker.isEmpty()) {
      return;
    }
    final Set<Territory> homeWaters =
        data.getMap().getNeighbors(capital, Matches.territoryIsWater());
    final Predicate<Unit> warship = Matches.unitIsSea().and(Matches.unitIsNotSeaTransport());
    final Optional<List<Unit>> strongestRival =
        ProUtils.getEnemyPlayers(player).stream()
            .map(enemy -> findFleetNear(homeWaters, enemy))
            .filter(fleet -> fleet.stream().anyMatch(warship))
            .max(
                Comparator.comparingInt(
                    fleet -> TuvUtils.getTuv(fleet, proData.getUnitValueMap())));
    if (strongestRival.isEmpty()) {
      return;
    }
    final List<Unit> rivalUnits = new ArrayList<>(strongestRival.get());
    final GamePlayer rival = rivalUnits.getFirst().getOwner();
    rivalUnits.addAll(
        ProPurchaseUtils.findBestFleet(
            rival, rival.getResources().getQuantity(Constants.PUS), data));
    final List<Unit> myUnits = findFleetNear(homeWaters, player);
    ProLogger.info(
        String.format(
            "Purchase fleet first: my fleet=%s, rival fleet with its next build=%s",
            summarizeUnits(myUnits), summarizeUnits(rivalUnits)));

    final List<ProPurchaseOption> fleetOptions =
        Stream.concat(
                purchaseOptions.getSeaDefenseOptions().stream().filter(o -> !o.isTransport()),
                purchaseOptions.getAirOptions().stream())
            .toList();
    final List<ProPlaceTerritory> seaPlaces =
        purchaseTerritories.values().stream()
            .flatMap(ppt -> ppt.getCanPlaceTerritories().stream())
            .filter(place -> place.getTerritory().isWater() && place.isCanHold())
            .sorted(Comparator.comparingDouble(ProPlaceTerritory::getStrategicValue).reversed())
            .distinct()
            .toList();
    for (final ProPlaceTerritory place : seaPlaces) {
      for (final ProPurchaseTerritory factory :
          getPurchaseTerritories(place, purchaseTerritories)) {
        final List<Unit> ships =
            selectShips(place, factory, purchaseTerritories, fleetOptions, myUnits, rivalUnits);
        if (!ships.isEmpty() && isSafeAtSea(place, purchaseTerritories, ships)) {
          resourceTracker.confirmTempPurchases();
          myUnits.addAll(ships);
          ProLogger.debug(place.getTerritory() + ", fleet first: " + summarizeUnits(ships));
          addUnitsToPlaceTerritory(place, ships, purchaseTerritories);
        } else {
          resourceTracker.clearTempPurchases();
        }
      }
    }
  }

  /** Temporarily buys ships at {@code factory} until {@code myUnits} with them beat the rival. */
  private List<Unit> selectShips(
      final ProPlaceTerritory place,
      final ProPurchaseTerritory factory,
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final List<ProPurchaseOption> fleetOptions,
      final List<Unit> myUnits,
      final List<Unit> rivalUnits) {
    final Territory sea = place.getTerritory();
    final List<ProPurchaseOption> options =
        ProPurchaseValidationUtils.findPurchaseOptionsForTerritory(
            proData, player, fleetOptions, sea, factory.getTerritory(), isBid);
    final List<Unit> ships = new ArrayList<>();
    final List<Unit> fleet = new ArrayList<>(myUnits);
    int remainingUnitProduction = factory.getRemainingUnitProduction();
    while (remainingUnitProduction > 0
        && calc.estimateAttackBattleResults(proData, sea, fleet, rivalUnits, List.of())
                .getWinPercentage()
            < proData.getWinPercentage()) {
      ProPurchaseValidationUtils.removeInvalidPurchaseOptions(
          proData,
          player,
          startOfTurnData,
          options,
          resourceTracker,
          remainingUnitProduction,
          ships,
          purchaseTerritories,
          0,
          sea);
      final List<Unit> placed = ProPurchaseUtils.getPlaceUnits(sea, purchaseTerritories);
      placed.addAll(ships);
      final int freeDeck = ProTransportUtils.getUnusedCarrierCapacity(player, sea, placed);
      final int freeLocalDeck =
          ProTransportUtils.getUnusedLocalCarrierCapacity(player, sea, placed);
      final boolean needDestroyer =
          rivalUnits.stream().anyMatch(Matches.unitHasSubBattleAbilities())
              && fleet.stream().noneMatch(Matches.unitIsDestroyer());
      final Map<ProPurchaseOption, Double> efficiencies = new HashMap<>();
      for (final ProPurchaseOption option : options) {
        efficiencies.put(
            option,
            option.getSeaDefenseEfficiency(
                data, myUnits, ships, needDestroyer, freeDeck, freeLocalDeck));
      }
      final Optional<ProPurchaseOption> selected =
          ProPurchaseUtils.randomizePurchaseOption(efficiencies, "Fleet First");
      if (selected.isEmpty()) {
        break;
      }
      final List<Unit> units = selected.get().createTempUnits();
      resourceTracker.tempPurchase(selected.get());
      remainingUnitProduction -= selected.get().getQuantity();
      ships.addAll(units);
      fleet.addAll(units);
    }
    return ships;
  }

  private boolean isSafeAtSea(
      final ProPlaceTerritory place,
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final List<Unit> ships) {
    final Territory sea = place.getTerritory();
    final ProTerritory attack = territoryManager.getEnemyAttackOptions().getMax(sea);
    if (attack == null) {
      return true;
    }
    final List<Unit> defenders = new ArrayList<>(place.getDefendingUnits());
    defenders.addAll(ProPurchaseUtils.getPlaceUnits(sea, purchaseTerritories));
    defenders.addAll(ships);
    final ProBattleResult result =
        calc.estimateDefendBattleResults(
            proData, sea, attack.getMaxUnits(), defenders, attack.getMaxBombardUnits());
    return result.getTuvSwing() < 0
        || result.getWinPercentage() < (100.0 - proData.getWinPercentage());
  }

  /**
   * The warships of {@code owner} that can sail to {@code homeWaters} within {@link
   * #NAVAL_RACE_TURNS}, the planes with them, and the planes in range of those waters.
   */
  private List<Unit> findFleetNear(final Set<Territory> homeWaters, final GamePlayer owner) {
    final Predicate<Unit> fightsAtSea =
        Matches.unitIsOwnedBy(owner)
            .and(Matches.unitIsNotLand())
            .and(Matches.unitIsNotSeaTransport())
            .and(Matches.unitIsNotInfrastructure());
    final List<Unit> fleet = new ArrayList<>();
    for (final Territory t : data.getMap().getTerritories()) {
      final List<Unit> units = t.getMatches(fightsAtSea);
      if (units.isEmpty()) {
        continue;
      }
      final int sailing = findDistance(homeWaters, t, Matches.territoryIsWater());
      final int flying = findDistance(homeWaters, t, it -> true);
      final List<Unit> ships =
          CollectionUtils.getMatches(
              units,
              u ->
                  Matches.unitIsSea().test(u)
                      && sailing <= NAVAL_RACE_TURNS * u.getUnitAttachment().getMovement(owner));
      fleet.addAll(ships);
      fleet.addAll(
          CollectionUtils.getMatches(
              units,
              u ->
                  Matches.unitIsAir().test(u)
                      && (!ships.isEmpty() || flying <= u.getUnitAttachment().getMovement(owner))));
    }
    return fleet;
  }

  private int findDistance(
      final Set<Territory> from, final Territory to, final Predicate<Territory> canPass) {
    return from.stream()
        .mapToInt(t -> data.getMap().getDistance(t, to, canPass))
        .filter(distance -> distance >= 0)
        .min()
        .orElse(Integer.MAX_VALUE);
  }

  private boolean canReachEnemyByLand(final Set<Territory> from) {
    // Impassable neutrals count as enemy territories, so the destination must be enterable too
    final Predicate<Territory> canEnter = ProMatches.territoryCanPotentiallyMoveLandUnits(player);
    return territoryManager
        .findClosestTerritory(from, canEnter, Matches.isTerritoryEnemy(player).and(canEnter))
        .isPresent();
  }

  /** Units that can't be shipped, or take up no room, are not cargo. */
  private static boolean anyFitsOn(
      final ProPurchaseOption transport, final List<ProPurchaseOption> cargoOptions) {
    final int capacity = transport.getUnitType().getUnitAttachment().getTransportCapacity();
    return cargoOptions.stream()
        .anyMatch(cargo -> cargo.getTransportCost() > 0 && cargo.getTransportCost() <= capacity);
  }

  private boolean shouldSaveUpForAFleet(
      final ProPurchaseOptionMap purchaseOptions,
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories) {
    if (resourceTracker.isEmpty()
        || purchaseOptions.getSeaDefenseOptions().isEmpty()
        || purchaseOptions.getSeaTransportOptions().isEmpty()) {
      return false;
    }
    if (purchaseOptions.getSeaTransportOptions().stream()
        .noneMatch(transport -> anyFitsOn(transport, purchaseOptions.getLandOptions()))) {
      // A fleet could carry none of the land units on sale.
      return false;
    }
    if (canReachEnemyByLand(purchaseTerritories.keySet())) {
      // An enemy territory is reachable by land, no need to save for a fleet.
      return false;
    }
    // See if we can reach the enemy by sea from a sea placement territory.
    var placeSeaTerritories = new HashSet<Territory>();
    int maxSeaUnitsThatCanBePlaced = 0;
    for (ProPurchaseTerritory purchaseTerritory : purchaseTerritories.values()) {
      boolean canProduceSeaUnits = false;
      for (ProPlaceTerritory placeTerritory : purchaseTerritory.getCanPlaceTerritories()) {
        if (placeTerritory.getTerritory().isWater()) {
          placeSeaTerritories.add(placeTerritory.getTerritory());
          canProduceSeaUnits = true;
        }
      }
      if (canProduceSeaUnits) {
        maxSeaUnitsThatCanBePlaced += purchaseTerritory.getUnitProduction();
      }
    }
    Optional<Territory> enemyLandReachableBySea =
        territoryManager.findClosestTerritory(
            placeSeaTerritories,
            ProMatches.territoryCanMoveSeaUnits(player, true),
            Matches.isTerritoryEnemy(player).and(Matches.territoryIsLand()));
    if (enemyLandReachableBySea.isEmpty()) {
      return false;
    }
    // Don't save up more if we already have enough PUs to buy the biggest fleet we can.
    IntegerMap<Resource> maxShipCost = new IntegerMap<>();
    Resource pus = player.getData().getResourceList().getResourceOrThrow(Constants.PUS);
    for (ProPurchaseOption option : purchaseOptions.getSeaDefenseOptions()) {
      if (option.getCost() > maxShipCost.getInt(pus)) {
        maxShipCost = option.getCosts();
      }
    }
    maxShipCost.multiplyAllValuesBy(maxSeaUnitsThatCanBePlaced);
    if (resourceTracker.hasEnough(maxShipCost)) {
      return false;
    }
    ProLogger.info("Saving up for a fleet, since enemy territories are only reachable by sea");
    return true;
  }

  void place(
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final IAbstractPlaceDelegate placeDelegate) {
    ProLogger.info("Starting place phase");

    setGameDataAndPlayerFromProData();
    territoryManager = new ProTerritoryManager(calc, proData);

    // Clear list of units to be consumed, since we only used for movement phase.
    // Additionally, we omit units in this list when checking for eligible units to consume, so
    // we need to clear it before we actually do placement.
    proData.getUnitsToBeConsumed().clear();

    if (purchaseTerritories != null) {
      // Place all units calculated during purchase phase
      // (land then sea to reduce failed placements)
      placePurchasedUnits(placeDelegate, purchaseTerritories, Matches.territoryIsWater().negate());
      placePurchasedUnits(placeDelegate, purchaseTerritories, Matches.territoryIsWater());
    }

    if (!player.getUnits().isEmpty()) {
      placeRemainingUnits(placeDelegate);
    }

    territoryManager = null;
  }

  private void placeRemainingUnits(IAbstractPlaceDelegate placeDelegate) {
    // Current data at the start of place
    ProLogger.debug("Remaining units to place: " + player.getUnits());

    // Find all place territories
    final Map<Territory, ProPurchaseTerritory> placeNonConstructionTerritories =
        ProPurchaseUtils.findPlaceTerritories(proData, player);
    final Set<Territory> placeTerritories = new HashSet<>();
    for (final Territory t : placeNonConstructionTerritories.keySet()) {
      for (final ProPlaceTerritory ppt :
          placeNonConstructionTerritories.get(t).getCanPlaceTerritories()) {
        placeTerritories.add(ppt.getTerritory());
      }
    }

    // Determine max enemy attack units and current allied defenders
    territoryManager.populateEnemyAttackOptions(
        new ArrayList<>(), new ArrayList<>(placeTerritories));
    findDefendersInPlaceTerritories(placeNonConstructionTerritories);

    // Prioritize land territories that need defended and place additional defenders
    final List<ProPlaceTerritory> needToDefendLandTerritories =
        prioritizeTerritoriesToDefend(placeNonConstructionTerritories, true);
    placeDefenders(placeNonConstructionTerritories, needToDefendLandTerritories, placeDelegate);

    // Prioritize sea territories that need defended and place additional defenders
    final List<ProPlaceTerritory> needToDefendSeaTerritories =
        prioritizeTerritoriesToDefend(placeNonConstructionTerritories, false);
    placeDefenders(placeNonConstructionTerritories, needToDefendSeaTerritories, placeDelegate);

    findStrategicValues(placeNonConstructionTerritories);

    // Prioritize place territories
    final List<ProPlaceTerritory> prioritizedTerritories =
        prioritizeLandTerritories(placeNonConstructionTerritories);
    for (final ProPurchaseTerritory ppt : placeNonConstructionTerritories.values()) {
      for (final ProPlaceTerritory placeTerritory : ppt.getCanPlaceTerritories()) {
        if (!prioritizedTerritories.contains(placeTerritory)) {
          prioritizedTerritories.add(placeTerritory);
        }
      }
    }

    // Place regular then isConstruction units (placeDelegate.getPlaceableUnits doesn't handle
    // combined)
    placeUnits(prioritizedTerritories, placeDelegate, Matches.unitIsNotConstruction());
    placeUnits(prioritizedTerritories, placeDelegate, Matches.unitIsConstruction());

    // The territories above all come from existing factories, so they can't take a new factory
    placeRemainingConstructions(placeDelegate);
  }

  /**
   * Places constructions, such as factories, that are left over from earlier turns or were given by
   * triggers. Any owned land is a candidate and the delegate decides what fits there.
   */
  private void placeRemainingConstructions(final IAbstractPlaceDelegate placeDelegate) {
    if (player.getMatches(Matches.unitIsConstruction()).isEmpty()) {
      return;
    }
    final List<Territory> candidates =
        CollectionUtils.getMatches(
            data.getMap().getTerritories(),
            Matches.isTerritoryOwnedBy(player)
                .and(ProMatches.territoryCanMoveLandUnits(player, false))
                .and(ProMatches.territoryIsNotConqueredUnlessPlacementCapturedAllowed(player))
                .and(
                    t ->
                        !placeDelegate
                            .getPlaceableUnits(player.getMatches(Matches.unitIsConstruction()), t)
                            .isError()));
    if (candidates.isEmpty()) {
      return;
    }

    // Find which candidates are likely to be lost
    territoryManager.populateEnemyAttackOptions(List.of(), candidates);
    final ProOtherMoveOptions enemyAttackOptions = territoryManager.getEnemyAttackOptions();
    final List<Territory> cantHold = new ArrayList<>();
    for (final Territory t : candidates) {
      if (enemyAttackOptions.getMax(t) == null) {
        continue;
      }
      final Set<Unit> attackers = new HashSet<>(enemyAttackOptions.getMax(t).getMaxUnits());
      attackers.addAll(enemyAttackOptions.getMax(t).getMaxAmphibUnits());
      final ProBattleResult result =
          calc.estimateDefendBattleResults(
              proData,
              t,
              attackers,
              t.getMatches(Matches.isUnitAllied(player)),
              enemyAttackOptions.getMax(t).getMaxBombardUnits());
      if (result.isHasLandUnitRemaining() || result.getTuvSwing() > 0) {
        cantHold.add(t);
      }
    }

    // Safe territories first, then by the same value used to choose where to buy a factory
    final Map<Territory, Double> values =
        ProTerritoryValueUtils.findTerritoryValues(
            proData, player, cantHold, List.of(), new HashSet<>(candidates));
    final Comparator<Territory> byValue =
        Comparator.comparingDouble(
            t -> {
              final int production =
                  TerritoryAttachment.get(t).map(TerritoryAttachment::getProduction).orElse(0);
              return values.get(t) * production + 0.1 * production;
            });
    final List<Territory> sorted = new ArrayList<>(candidates);
    sorted.sort(
        Comparator.<Territory, Boolean>comparing(cantHold::contains)
            .thenComparing(byValue.reversed()));

    // Units that survive the turn are better kept than handed to the enemy
    if (Properties.getUnplacedUnitsLive(data.getProperties())) {
      sorted.removeAll(cantHold);
    }

    for (final Territory t : sorted) {
      final PlaceableUnits placeableUnits =
          placeDelegate.getPlaceableUnits(player.getMatches(Matches.unitIsConstruction()), t);
      if (placeableUnits.isError()) {
        continue;
      }
      final List<Unit> units = new ArrayList<>(placeableUnits.getUnits());
      final int maxUnits = placeableUnits.getMaxUnits();
      final List<Unit> unitsToPlace =
          maxUnits == -1 ? units : units.subList(0, Math.min(maxUnits, units.size()));
      ProLogger.debug(t + ", placedConstructions=" + unitsToPlace);
      doPlace(t, unitsToPlace, placeDelegate);
    }
  }

  private void placePurchasedUnits(
      IAbstractPlaceDelegate placeDelegate,
      Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      Predicate<Territory> territoryPredicate) {
    // Factories that share a sea zone place there together, for the planes that wait for carriers
    final Map<Territory, List<Unit>> plannedUnits = new LinkedHashMap<>();
    for (final ProPurchaseTerritory t : purchaseTerritories.values()) {
      for (final ProPlaceTerritory ppt : t.getCanPlaceTerritories()) {
        if (territoryPredicate.test(ppt.getTerritory())) {
          plannedUnits
              .computeIfAbsent(ppt.getTerritory(), key -> new ArrayList<>())
              .addAll(ppt.getPlaceUnits());
        }
      }
    }
    plannedUnits.forEach(
        (territory, planned) -> {
          final List<Unit> unitsToPlace = new ArrayList<>();
          for (final Unit placeUnit : planned) {
            for (final Unit myUnit : player.getUnitCollection()) {
              if (myUnit.getType().equals(placeUnit.getType()) && !unitsToPlace.contains(myUnit)) {
                unitsToPlace.add(myUnit);
                break;
              }
            }
          }
          doPlace(
              data.getMap().getTerritoryOrNull(territory.getName()), unitsToPlace, placeDelegate);
          ProLogger.debug(territory + " placed units: " + unitsToPlace);
        });
  }

  private void findDefendersInPlaceTerritories(
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories) {
    ProLogger.info("Find defenders in possible place territories");
    for (final ProPurchaseTerritory ppt : purchaseTerritories.values()) {
      for (final ProPlaceTerritory placeTerritory : ppt.getCanPlaceTerritories()) {
        final Territory t = placeTerritory.getTerritory();
        final List<Unit> units = t.getMatches(Matches.isUnitAllied(player));
        placeTerritory.setDefendingUnits(units);
        ProLogger.debug(t + " has numDefenders=" + units.size());
      }
    }
  }

  private void findStrategicValues(final Map<Territory, ProPurchaseTerritory> purchaseTerritories) {
    ProLogger.info("Find strategic value for place territories");
    final Set<Territory> territoriesToCheck = new HashSet<>();
    for (final ProPurchaseTerritory t : purchaseTerritories.values()) {
      for (final ProPlaceTerritory ppt : t.getCanPlaceTerritories()) {
        territoriesToCheck.add(ppt.getTerritory());
      }
    }
    final Map<Territory, Double> territoryValueMap =
        ProTerritoryValueUtils.findTerritoryValues(
            proData, player, List.of(), List.of(), territoriesToCheck);
    for (final ProPurchaseTerritory t : purchaseTerritories.values()) {
      for (final ProPlaceTerritory ppt : t.getCanPlaceTerritories()) {
        ppt.setStrategicValue(territoryValueMap.get(ppt.getTerritory()));
        ProLogger.debug(ppt.getTerritory() + ", strategicValue=" + ppt.getStrategicValue());
      }
    }
  }

  private List<ProPlaceTerritory> prioritizeTerritoriesToDefend(
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories, final boolean isLand) {

    ProLogger.info("Prioritize territories to defend with isLand=" + isLand);

    final ProOtherMoveOptions enemyAttackOptions = territoryManager.getEnemyAttackOptions();

    // Determine which territories need defended
    final Set<ProPlaceTerritory> needToDefendTerritories = new HashSet<>();
    for (final ProPurchaseTerritory ppt : purchaseTerritories.values()) {

      // Check if any of the place territories can't be held with current defenders
      for (final ProPlaceTerritory placeTerritory : ppt.getCanPlaceTerritories()) {
        final Territory t = placeTerritory.getTerritory();
        if (enemyAttackOptions.getMax(t) == null
            || (t.isWater() && placeTerritory.getDefendingUnits().isEmpty())
            || (isLand && t.isWater())
            || (!isLand && !t.isWater())) {
          continue;
        }

        // Find current battle result
        final Collection<Unit> enemyAttackingUnits =
            new HashSet<>(enemyAttackOptions.getMax(t).getMaxUnits());
        enemyAttackingUnits.addAll(enemyAttackOptions.getMax(t).getMaxAmphibUnits());
        final ProBattleResult result =
            calc.calculateBattleResults(
                proData,
                t,
                enemyAttackingUnits,
                defendersIncludingBought(placeTerritory),
                enemyAttackOptions.getMax(t).getMaxBombardUnits());
        placeTerritory.setMinBattleResult(result);
        double holdValue = 0;
        if (t.isWater()) {
          final double unitValue =
              TuvUtils.getTuv(
                  CollectionUtils.getMatches(
                      placeTerritory.getDefendingUnits(), Matches.unitIsOwnedBy(player)),
                  proData.getUnitValueMap());
          holdValue = unitValue / 8;
        }
        ProLogger.trace(
            t.getName()
                + " TUVSwing="
                + result.getTuvSwing()
                + ", win%="
                + result.getWinPercentage()
                + ", hasLandUnitRemaining="
                + result.isHasLandUnitRemaining()
                + ", holdValue="
                + holdValue
                + ", enemyAttackers="
                + summarizeUnits(enemyAttackingUnits)
                + ", defenders="
                + summarizeUnits(placeTerritory.getDefendingUnits()));

        // If it can't currently be held then add to list
        final boolean isLandAndCanOnlyBeAttackedByAir =
            !t.isWater()
                && !enemyAttackingUnits.isEmpty()
                && enemyAttackingUnits.stream().allMatch(Matches.unitIsAir());
        if ((!t.isWater() && result.isHasLandUnitRemaining())
            || result.getTuvSwing() > holdValue
            || (t.equals(proData.getMyCapital())
                && !isLandAndCanOnlyBeAttackedByAir
                && result.getWinPercentage() > (100 - proData.getWinPercentage()))) {
          needToDefendTerritories.add(placeTerritory);
        }
      }
    }

    // Calculate value of defending territory
    for (final ProPlaceTerritory placeTerritory : needToDefendTerritories) {
      final Territory t = placeTerritory.getTerritory();

      final boolean isFactory = ProMatches.territoryHasInfraFactoryAndIsOwnedLand(player).test(t);

      // Determine production value and if it is an enemy capital
      int production = TerritoryAttachment.get(t).map(TerritoryAttachment::getProduction).orElse(0);

      // Determine defending unit value
      double defendingUnitValue =
          TuvUtils.getTuv(placeTerritory.getDefendingUnits(), proData.getUnitValueMap());
      if (t.isWater()
          && placeTerritory.getDefendingUnits().stream().noneMatch(Matches.unitIsOwnedBy(player))) {
        defendingUnitValue = 0;
      }

      // Calculate defense value for prioritization
      final double territoryValue =
          ProScoring.landDefensePriority(
              production, isFactory, defendingUnitValue, t.equals(proData.getMyCapital()));
      placeTerritory.setDefenseValue(territoryValue);
    }

    // Remove any territories with negative defense value
    needToDefendTerritories.removeIf(ppt -> ppt.getDefenseValue() <= 0);

    // Sort territories by value
    final List<ProPlaceTerritory> sortedTerritories = new ArrayList<>(needToDefendTerritories);
    sortedTerritories.sort(
        Comparator.comparingDouble(ProPlaceTerritory::getDefenseValue).reversed());
    for (final ProPlaceTerritory placeTerritory : sortedTerritories) {
      ProLogger.debug(
          placeTerritory.toString() + " defenseValue=" + placeTerritory.getDefenseValue());
    }
    return sortedTerritories;
  }

  /**
   * The units on the board plus those already bought for it this turn. A bid counts the board only:
   * stock Hard buys in several passes there, and counting them would change where its bid goes.
   */
  private List<Unit> defendersIncludingBought(final ProPlaceTerritory placeTerritory) {
    final List<Unit> defenders = new ArrayList<>(placeTerritory.getDefendingUnits());
    if (!isBid) {
      defenders.addAll(placeTerritory.getPlaceUnits());
    }
    return defenders;
  }

  private void purchaseDefenders(
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final List<ProPlaceTerritory> needToDefendTerritories,
      final List<ProPurchaseOption> defensePurchaseOptions,
      final List<ProPurchaseOption> zeroMoveDefensePurchaseOptions,
      final List<ProPurchaseOption> airPurchaseOptions,
      final boolean isLand) {
    if (resourceTracker.isEmpty()) {
      return;
    }
    ProLogger.info("Purchase defenders with resources: " + resourceTracker + ", isLand=" + isLand);

    final ProOtherMoveOptions enemyAttackOptions = territoryManager.getEnemyAttackOptions();

    // Loop through prioritized territories and purchase defenders
    for (final ProPlaceTerritory placeTerritory : needToDefendTerritories) {
      final Territory t = placeTerritory.getTerritory();
      ProLogger.debug(
          "Purchasing defenders for "
              + t.getName()
              + ", enemyAttackers="
              + summarizeUnits(enemyAttackOptions.getMax(t).getMaxUnits())
              + ", amphibEnemyAttackers="
              + summarizeUnits(enemyAttackOptions.getMax(t).getMaxAmphibUnits())
              + ", defenders="
              + summarizeUnits(placeTerritory.getDefendingUnits()));

      // Hard Beta buys no warships to defend a sea zone whose warships already match the enemy
      // warships that can reach it: the rest of the threat is air, which more ships answer badly.
      if (proData.isBeta() && !isLand) {
        final List<Unit> enemyUnits = new ArrayList<>(enemyAttackOptions.getMax(t).getMaxUnits());
        enemyUnits.addAll(enemyAttackOptions.getMax(t).getMaxAmphibUnits());
        final List<Unit> myUnits = new ArrayList<>(placeTerritory.getDefendingUnits());
        myUnits.addAll(ProPurchaseUtils.getPlaceUnits(t, purchaseTerritories));
        if (warshipsMatchEnemyWarships(myUnits, enemyUnits)) {
          ProLogger.trace(t + ", own warships match enemy warships, buying no sea defenders");
          continue;
        }
      }

      // Find local owned units
      final List<Unit> ownedLocalUnits = t.getMatches(Matches.unitIsOwnedBy(player));
      int unusedCarrierCapacity = startingUnusedCarrierCapacity(t);
      int unusedLocalCarrierCapacity =
          ProTransportUtils.getUnusedLocalCarrierCapacity(player, t, new ArrayList<>());
      ProLogger.trace(
          t
              + ", unusedCarrierCapacity="
              + unusedCarrierCapacity
              + ", unusedLocalCarrierCapacity="
              + unusedLocalCarrierCapacity);

      // Determine if destroyer is needed
      boolean needDestroyer =
          enemyAttackOptions.getMax(t).getMaxUnits().stream()
                  .anyMatch(Matches.unitHasSubBattleAbilities())
              && ownedLocalUnits.stream().noneMatch(Matches.unitIsDestroyer());

      // Find all purchase territories for place territory
      final List<Unit> unitsToPlace = new ArrayList<>();
      ProBattleResult finalResult = new ProBattleResult();
      final List<ProPurchaseTerritory> selectedPurchaseTerritories =
          getPurchaseTerritories(placeTerritory, purchaseTerritories);
      for (final ProPurchaseTerritory purchaseTerritory : selectedPurchaseTerritories) {
        // Check remaining production
        int remainingUnitProduction = purchaseTerritory.getRemainingUnitProduction();
        int remainingConstructions =
            ProPurchaseUtils.getMaxConstructions(zeroMoveDefensePurchaseOptions);
        ProLogger.debug(
            purchaseTerritory.getTerritory()
                + ", remainingUnitProduction="
                + remainingUnitProduction
                + ", remainingConstructions="
                + remainingConstructions);
        if (remainingUnitProduction <= 0 && remainingConstructions <= 0) {
          continue;
        }

        // Find defenders that can be produced in this territory
        final List<ProPurchaseOption> allDefensePurchaseOptions =
            new ArrayList<>(defensePurchaseOptions);
        allDefensePurchaseOptions.addAll(zeroMoveDefensePurchaseOptions);
        final List<ProPurchaseOption> purchaseOptionsForTerritory =
            ProPurchaseValidationUtils.findPurchaseOptionsForTerritory(
                proData,
                player,
                allDefensePurchaseOptions,
                t,
                purchaseTerritory.getTerritory(),
                isBid);
        purchaseOptionsForTerritory.addAll(airPurchaseOptions);

        // Purchase necessary defenders
        while (true) {
          // Select purchase option
          removeInvalidPurchaseOptions(
              purchaseOptionsForTerritory,
              remainingUnitProduction,
              unitsToPlace,
              purchaseTerritories,
              remainingConstructions,
              t);
          final Map<ProPurchaseOption, Double> defenseEfficiencies = new HashMap<>();
          // Hard Beta scores defenders without the attack bonus they give, so it buys infantry
          // and armour rather than artillery for a territory it has to hold.
          final boolean noAttackSupport = proData.isBeta() && isLand;
          for (final ProPurchaseOption ppo : purchaseOptionsForTerritory) {
            if (noAttackSupport) {
              defenseEfficiencies.put(
                  ppo,
                  ppo.getDefenseEfficiencyWithoutAttackSupport(
                      1, data, ownedLocalUnits, unitsToPlace));
            } else if (isLand) {
              defenseEfficiencies.put(
                  ppo, ppo.getDefenseEfficiency(1, data, ownedLocalUnits, unitsToPlace));
            } else {
              defenseEfficiencies.put(
                  ppo,
                  ppo.getSeaDefenseEfficiency(
                      data,
                      ownedLocalUnits,
                      unitsToPlace,
                      needDestroyer,
                      unusedCarrierCapacity,
                      unusedLocalCarrierCapacity));
            }
          }
          final Optional<ProPurchaseOption> optionalSelectedOption =
              ProPurchaseUtils.randomizePurchaseOption(defenseEfficiencies, "Defense");
          if (optionalSelectedOption.isEmpty()) {
            break;
          }
          final ProPurchaseOption selectedOption = optionalSelectedOption.get();
          if (selectedOption.isDestroyer()) {
            needDestroyer = false;
          }

          // Create new temp units
          resourceTracker.tempPurchase(selectedOption);
          if (selectedOption.isConstruction()) {
            remainingConstructions -= selectedOption.getQuantity();
          } else {
            remainingUnitProduction -= selectedOption.getQuantity();
          }
          unitsToPlace.addAll(selectedOption.createTempUnits());
          if (selectedOption.isCarrier() || selectedOption.isAir()) {
            unusedCarrierCapacity =
                ProTransportUtils.getUnusedCarrierCapacity(player, t, unitsToPlace);
            unusedLocalCarrierCapacity =
                ProTransportUtils.getUnusedLocalCarrierCapacity(player, t, unitsToPlace);
          }
          ProLogger.trace(
              "Selected unit="
                  + selectedOption.getUnitType().getName()
                  + ", unusedCarrierCapacity="
                  + unusedCarrierCapacity
                  + ", unusedLocalCarrierCapacity="
                  + unusedLocalCarrierCapacity);

          // Find current battle result
          final Set<Unit> enemyAttackingUnits =
              new HashSet<>(enemyAttackOptions.getMax(t).getMaxUnits());
          enemyAttackingUnits.addAll(enemyAttackOptions.getMax(t).getMaxAmphibUnits());
          final List<Unit> defenders = defendersIncludingBought(placeTerritory);
          defenders.addAll(unitsToPlace);
          finalResult =
              calc.calculateBattleResults(
                  proData,
                  t,
                  enemyAttackingUnits,
                  defenders,
                  enemyAttackOptions.getMax(t).getMaxBombardUnits());

          // Break if it can be held
          if (ProScoring.isHeld(
              finalResult, t.equals(proData.getMyCapital()), proData.getWinPercentage())) {
            break;
          }
        }
      }

      // Check to see if its worth trying to defend the territory
      final boolean hasLocalSuperiority =
          ProBattleUtils.territoryHasLocalLandSuperiority(
              proData, t, ProBattleUtils.SHORT_RANGE, player, purchaseTerritories);
      if (!finalResult.isHasLandUnitRemaining()
          || (finalResult.getTuvSwing() - resourceTracker.getTempPUs(data) / 2f)
              < placeTerritory.getMinBattleResult().getTuvSwing()
          || t.equals(proData.getMyCapital())
          || (!t.isWater() && hasLocalSuperiority)) {
        resourceTracker.confirmTempPurchases();
        ProLogger.trace(
            t
                + ", placedUnits="
                + unitsToPlace
                + ", TUVSwing="
                + finalResult.getTuvSwing()
                + ", hasLandUnitRemaining="
                + finalResult.isHasLandUnitRemaining()
                + ", hasLocalSuperiority="
                + hasLocalSuperiority);
        addUnitsToPlaceTerritory(placeTerritory, unitsToPlace, purchaseTerritories);
      } else {
        resourceTracker.clearTempPurchases();
        setCantHoldPlaceTerritory(placeTerritory, purchaseTerritories);
        ProLogger.trace(
            t
                + ", unable to defend with placedUnits="
                + unitsToPlace
                + ", TUVSwing="
                + finalResult.getTuvSwing()
                + ", minTUVSwing="
                + placeTerritory.getMinBattleResult().getTuvSwing());
      }
    }
  }

  private List<ProPlaceTerritory> prioritizeLandTerritories(
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories) {

    ProLogger.info("Prioritize land territories to place");

    // Get all land place territories
    final List<ProPlaceTerritory> prioritizedLandTerritories = new ArrayList<>();
    for (final ProPurchaseTerritory ppt : purchaseTerritories.values()) {
      for (final ProPlaceTerritory placeTerritory : ppt.getCanPlaceTerritories()) {
        final Territory t = placeTerritory.getTerritory();
        if (!t.isWater() && placeTerritory.getStrategicValue() >= 1 && placeTerritory.isCanHold()) {
          final boolean hasEnemyNeighbors =
              !data.getMap().getNeighbors(t, ProMatches.territoryIsEnemyLand(player)).isEmpty();
          final Set<Territory> nearbyLandTerritories =
              data.getMap()
                  .getNeighbors(t, 9, ProMatches.territoryCanPotentiallyMoveLandUnits(player));
          final int numNearbyEnemyTerritories =
              CollectionUtils.countMatches(
                  nearbyLandTerritories,
                  Matches.isTerritoryOwnedByAnyOf(ProUtils.getPotentialEnemyPlayers(player)));
          final boolean hasLocalLandSuperiority =
              ProBattleUtils.territoryHasLocalLandSuperiority(
                  proData, t, ProBattleUtils.SHORT_RANGE, player);
          if (hasEnemyNeighbors || numNearbyEnemyTerritories >= 3 || !hasLocalLandSuperiority) {
            prioritizedLandTerritories.add(placeTerritory);
          }
        }
      }
    }

    // Sort territories by value
    prioritizedLandTerritories.sort(
        Comparator.comparingDouble(ProPlaceTerritory::getStrategicValue).reversed());
    for (final ProPlaceTerritory placeTerritory : prioritizedLandTerritories) {
      ProLogger.debug(
          placeTerritory.toString() + " strategicValue=" + placeTerritory.getStrategicValue());
    }
    return prioritizedLandTerritories;
  }

  private void purchaseAaUnits(
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final List<ProPlaceTerritory> prioritizedLandTerritories,
      final List<ProPurchaseOption> specialPurchaseOptions) {

    if (resourceTracker.isEmpty()) {
      return;
    }
    ProLogger.info("Purchase AA units with resources: " + resourceTracker);

    final ProOtherMoveOptions enemyAttackOptions = territoryManager.getEnemyAttackOptions();

    // Loop through prioritized territories and purchase AA units
    for (final ProPlaceTerritory placeTerritory : prioritizedLandTerritories) {
      final Territory t = placeTerritory.getTerritory();
      ProLogger.debug("Checking AA place for " + t);

      // Check if any enemy attackers
      if (enemyAttackOptions.getMax(t) == null) {
        continue;
      }

      // Check remaining production
      final int remainingUnitProduction = purchaseTerritories.get(t).getRemainingUnitProduction();
      ProLogger.debug(t + ", remainingUnitProduction=" + remainingUnitProduction);
      if (remainingUnitProduction <= 0) {
        continue;
      }

      // Check if territory needs AA
      final boolean enemyCanBomb =
          enemyAttackOptions.getMax(t).getMaxUnits().stream()
              .anyMatch(Matches.unitIsStrategicBomber());
      final boolean territoryCanBeBombed =
          t.anyUnitsMatch(Matches.unitCanProduceUnitsAndCanBeDamaged());
      final boolean hasAaBombingDefense = t.anyUnitsMatch(Matches.unitIsAaForBombingThisUnitOnly());
      ProLogger.debug(
          t
              + ", enemyCanBomb="
              + enemyCanBomb
              + ", territoryCanBeBombed="
              + territoryCanBeBombed
              + ", hasAABombingDefense="
              + hasAaBombingDefense);
      if (!enemyCanBomb || !territoryCanBeBombed || hasAaBombingDefense) {
        continue;
      }

      // Remove options that cost too much PUs or production
      final List<ProPurchaseOption> purchaseOptionsForTerritory =
          ProPurchaseValidationUtils.findPurchaseOptionsForTerritory(
              proData, player, specialPurchaseOptions, t, isBid);
      removeInvalidPurchaseOptions(
          purchaseOptionsForTerritory,
          remainingUnitProduction,
          List.of(),
          purchaseTerritories,
          0,
          t);
      if (purchaseOptionsForTerritory.isEmpty()) {
        continue;
      }

      // Determine most cost-efficient units that can be produced in this territory
      ProPurchaseOption bestAaOption = null;
      int minCost = Integer.MAX_VALUE;
      for (final ProPurchaseOption ppo : purchaseOptionsForTerritory) {
        final boolean isAaForBombing =
            Matches.unitTypeIsAaForBombingThisUnitOnly().test(ppo.getUnitType());
        if (isAaForBombing
            && ppo.getCost() < minCost
            && !Matches.unitTypeConsumesUnitsOnCreation().test(ppo.getUnitType())) {
          bestAaOption = ppo;
          minCost = ppo.getCost();
        }
      }

      // Check if there aren't any available units
      if (bestAaOption == null) {
        continue;
      }
      ProLogger.trace("Best AA unit: " + bestAaOption.getUnitType().getName());

      // Create new temp units
      resourceTracker.purchase(bestAaOption);
      addUnitsToPlace(placeTerritory, bestAaOption.createTempUnits());
    }
  }

  private void purchaseLandUnits(
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final List<ProPlaceTerritory> prioritizedLandTerritories,
      final ProPurchaseOptionMap purchaseOptions) {

    final List<Unit> unplacedUnits = player.getMatches(Matches.unitIsNotSea());
    if (resourceTracker.isEmpty() && unplacedUnits.isEmpty()) {
      return;
    }
    ProLogger.info("Purchase land units with resources: " + resourceTracker);
    if (!unplacedUnits.isEmpty()) {
      ProLogger.info("Purchase land units with unplaced units=" + unplacedUnits);
    }

    // Loop through prioritized territories and purchase land units
    final Set<Territory> territoriesToCheck = new HashSet<>();
    final Predicate<Territory> canMoveLandUnits =
        ProMatches.territoryCanPotentiallyMoveLandUnits(player);
    final Predicate<Territory> isEnemyTerritory =
        Matches.isTerritoryOwnedByAnyOf(ProUtils.getEnemyPlayers(player));
    for (final ProPlaceTerritory placeTerritory : prioritizedLandTerritories) {
      final Set<Territory> landTerritories =
          data.getMap().getNeighbors(placeTerritory.getTerritory(), 9, canMoveLandUnits);
      territoriesToCheck.addAll(CollectionUtils.getMatches(landTerritories, isEnemyTerritory));
    }
    final Map<Territory, Double> territoryValueMap =
        ProTerritoryValueUtils.findTerritoryValues(
            proData, player, List.of(), List.of(), territoriesToCheck);
    for (final ProPlaceTerritory placeTerritory : prioritizedLandTerritories) {
      final Territory t = placeTerritory.getTerritory();
      ProLogger.debug("Checking land place for " + t.getName());

      // Check remaining production
      int remainingUnitProduction = purchaseTerritories.get(t).getRemainingUnitProduction();
      ProLogger.debug(t + ", remainingUnitProduction=" + remainingUnitProduction);
      if (remainingUnitProduction <= 0) {
        continue;
      }

      // Determine most cost-efficient units that can be produced in this territory
      final List<ProPurchaseOption> landFodderOptions =
          ProPurchaseValidationUtils.findPurchaseOptionsForTerritory(
              proData, player, purchaseOptions.getLandFodderOptions(), t, isBid);
      final List<ProPurchaseOption> landAttackOptions =
          ProPurchaseValidationUtils.findPurchaseOptionsForTerritory(
              proData, player, purchaseOptions.getLandAttackOptions(), t, isBid);
      final List<ProPurchaseOption> landDefenseOptions =
          ProPurchaseValidationUtils.findPurchaseOptionsForTerritory(
              proData, player, purchaseOptions.getLandDefenseOptions(), t, isBid);

      // Determine enemy distance and locally owned units
      int enemyDistance =
          ProUtils.getClosestEnemyOrNeutralLandTerritoryDistance(
              data, player, t, territoryValueMap);
      if (enemyDistance <= 0) {
        enemyDistance = 10;
      }
      final int fodderPercent = 80 - enemyDistance * 5;
      ProLogger.debug(t + ", enemyDistance=" + enemyDistance + ", fodderPercent=" + fodderPercent);
      final Set<Territory> neighbors =
          data.getMap().getNeighbors(t, 2, ProMatches.territoryCanMoveLandUnits(player, false));
      neighbors.add(t);
      final List<Unit> ownedLocalUnits = new ArrayList<>();
      for (final Territory neighbor : neighbors) {
        ownedLocalUnits.addAll(neighbor.getMatches(Matches.unitIsOwnedBy(player)));
      }

      final ProTerritory maxEnemyAttack = territoryManager.getEnemyAttackOptions().getMax(t);
      final boolean enemyLandCanAttack =
          maxEnemyAttack != null
              && (maxEnemyAttack.getMaxUnits().stream().anyMatch(Matches.unitIsLand())
                  || !maxEnemyAttack.getMaxAmphibUnits().isEmpty());

      // Check for unplaced units
      final List<Unit> unitsToPlace = new ArrayList<>();
      for (final Iterator<Unit> it = unplacedUnits.iterator();
          it.hasNext() && remainingUnitProduction > 0; ) {
        final Unit u = it.next();
        unitsToPlace.add(u);
        if (ProPurchaseValidationUtils.canUnitsBePlaced(
            proData, unitsToPlace, player, t, t, isBid)) {
          remainingUnitProduction--;
          it.remove();
          ProLogger.trace("Selected unplaced unit=" + u);
        } else {
          unitsToPlace.removeLast();
        }
      }

      // Purchase as many units as possible
      int addedFodderUnits = 0;
      double attackAndDefenseDifference = 0;
      boolean selectFodderUnit = true;
      while (true) {
        // Remove options that cost too much PUs or production
        removeInvalidPurchaseOptions(
            landFodderOptions, remainingUnitProduction, unitsToPlace, purchaseTerritories, 0, t);
        removeInvalidPurchaseOptions(
            landAttackOptions, remainingUnitProduction, unitsToPlace, purchaseTerritories, 0, t);
        removeInvalidPurchaseOptions(
            landDefenseOptions, remainingUnitProduction, unitsToPlace, purchaseTerritories, 0, t);

        // Select purchase option
        Optional<ProPurchaseOption> optionalSelectedOption = Optional.empty();
        if (!selectFodderUnit && attackAndDefenseDifference > 0 && !landDefenseOptions.isEmpty()) {
          final Map<ProPurchaseOption, Double> defenseEfficiencies = new HashMap<>();
          for (final ProPurchaseOption ppo : landDefenseOptions) {
            defenseEfficiencies.put(
                ppo, ppo.getDefenseEfficiency(enemyDistance, data, ownedLocalUnits, unitsToPlace));
          }
          optionalSelectedOption =
              ProPurchaseUtils.randomizePurchaseOption(defenseEfficiencies, "Land Defense");
        } else if (!selectFodderUnit && !landAttackOptions.isEmpty()) {
          final Map<ProPurchaseOption, Double> attackEfficiencies = new HashMap<>();
          // In Hard Beta, units placed where enemy land units can attack will defend first:
          // score them so.
          final boolean scoreAsDefenders = proData.isBeta() && enemyLandCanAttack;
          for (final ProPurchaseOption ppo : landAttackOptions) {
            attackEfficiencies.put(
                ppo,
                scoreAsDefenders
                    ? ppo.getDefenseEfficiencyWithoutAttackSupport(
                        enemyDistance, data, ownedLocalUnits, unitsToPlace)
                    : ppo.getAttackEfficiency(enemyDistance, data, ownedLocalUnits, unitsToPlace));
          }
          optionalSelectedOption =
              ProPurchaseUtils.randomizePurchaseOption(attackEfficiencies, "Land Attack");
        } else if (!landFodderOptions.isEmpty()) {
          final Map<ProPurchaseOption, Double> fodderEfficiencies = new HashMap<>();
          for (final ProPurchaseOption ppo : landFodderOptions) {
            fodderEfficiencies.put(
                ppo, ppo.getFodderEfficiency(enemyDistance, data, ownedLocalUnits, unitsToPlace));
          }
          optionalSelectedOption =
              ProPurchaseUtils.randomizePurchaseOption(fodderEfficiencies, "Land Fodder");
          if (optionalSelectedOption.isPresent()) {
            addedFodderUnits += optionalSelectedOption.get().getQuantity();
          }
        }
        if (optionalSelectedOption.isEmpty()) {
          break;
        }
        final ProPurchaseOption selectedOption = optionalSelectedOption.get();

        // Create new temp units
        resourceTracker.purchase(selectedOption);
        remainingUnitProduction -= selectedOption.getQuantity();
        unitsToPlace.addAll(selectedOption.createTempUnits());
        attackAndDefenseDifference += (selectedOption.getAttack() - selectedOption.getDefense());
        selectFodderUnit = ((double) addedFodderUnits / unitsToPlace.size() * 100) <= fodderPercent;
        ProLogger.trace("Selected unit=" + selectedOption.getUnitType().getName());
      }

      // Add units to place territory
      addUnitsToPlace(placeTerritory, unitsToPlace);
    }
  }

  private void purchaseFactory(
      final Map<Territory, ProPurchaseTerritory> factoryPurchaseTerritories,
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final List<ProPlaceTerritory> prioritizedLandTerritories,
      final ProPurchaseOptionMap purchaseOptions,
      final boolean hasExtraPUs) {

    if (resourceTracker.isEmpty()) {
      return;
    }
    ProLogger.info(
        "Purchase factory with resources: " + resourceTracker + ", hasExtraPUs=" + hasExtraPUs);

    // Beta spends extra PUs only on a factory whose slots a front needs, and is as strict about its
    // production and safety as without extra PUs
    final boolean isForSlots = proData.isBeta() && hasExtraPUs;
    final ProOtherMoveOptions enemyAttackOptions = territoryManager.getEnemyAttackOptions();

    // Only try to purchase a factory if all production was used in prioritized land territories
    for (final ProPlaceTerritory placeTerritory : prioritizedLandTerritories) {
      final Territory t = placeTerritory.getTerritory();
      if (purchaseTerritories.get(t).getRemainingUnitProduction() > 0) {
        ProLogger.debug("Not purchasing a factory since remaining land production in " + t);
        return;
      }
    }

    // Find all owned land territories that weren't conquered and don't already have a factory
    final List<Territory> possibleFactoryTerritories =
        CollectionUtils.getMatches(
            data.getMap().getTerritories(),
            ProMatches.territoryHasNoInfraFactoryAndIsOwnedLand(player)
                .and(ProMatches.territoryIsNotConqueredUnlessPlacementCapturedAllowed(player)));
    possibleFactoryTerritories.removeAll(factoryPurchaseTerritories.keySet());
    final Set<Territory> purchaseFactoryTerritories = new HashSet<>();
    final List<Territory> territoriesThatCantBeHeld = new ArrayList<>();
    for (final Territory t : possibleFactoryTerritories) {

      // Only consider territories with production of at least 3 unless there are still remaining
      // PUs
      final int production =
          TerritoryAttachment.get(t).map(TerritoryAttachment::getProduction).orElse(0);
      if ((production < 3 && (!hasExtraPUs || isForSlots)) || production < 2) {
        continue;
      }

      // Check if no enemy attackers and that it wasn't conquered this turn
      if (enemyAttackOptions.getMax(t) == null) {
        purchaseFactoryTerritories.add(t);
        ProLogger.trace("Possible factory since no enemy attackers: " + t.getName());
      } else {

        // Find current battle result
        final List<Unit> defenders = t.getMatches(Matches.isUnitAllied(player));
        if (isForSlots) {
          // My army next door steps back to guard it, unless it has a factory of its own to guard
          data
              .getMap()
              .getNeighbors(t, ProMatches.territoryCanMoveLandUnits(player, false))
              .stream()
              .filter(ProMatches.territoryHasInfraFactoryAndIsLand().negate())
              .forEach(
                  near ->
                      defenders.addAll(
                          near.getMatches(
                              Matches.unitIsOwnedBy(player)
                                  .and(Matches.unitIsLand())
                                  .and(Matches.unitIsNotInfrastructure()))));
        }
        final Set<Unit> enemyAttackingUnits =
            new HashSet<>(enemyAttackOptions.getMax(t).getMaxUnits());
        enemyAttackingUnits.addAll(enemyAttackOptions.getMax(t).getMaxAmphibUnits());
        final ProBattleResult result =
            calc.estimateDefendBattleResults(
                proData,
                t,
                enemyAttackingUnits,
                defenders,
                enemyAttackOptions.getMax(t).getMaxBombardUnits());

        // Check if it can't be held or if it can then that it wasn't conquered this turn
        if (result.isHasLandUnitRemaining() || result.getTuvSwing() > 0) {
          territoriesThatCantBeHeld.add(t);
          ProLogger.trace(
              "Can't hold territory: "
                  + t.getName()
                  + ", hasLandUnitRemaining="
                  + result.isHasLandUnitRemaining()
                  + ", TUVSwing="
                  + result.getTuvSwing()
                  + ", enemyAttackers="
                  + enemyAttackingUnits.size()
                  + ", myDefenders="
                  + defenders.size());
        } else {
          purchaseFactoryTerritories.add(t);
          ProLogger.trace(
              "Possible factory: "
                  + t.getName()
                  + ", hasLandUnitRemaining="
                  + result.isHasLandUnitRemaining()
                  + ", TUVSwing="
                  + result.getTuvSwing()
                  + ", enemyAttackers="
                  + enemyAttackingUnits.size()
                  + ", myDefenders="
                  + defenders.size());
        }
      }
    }
    ProLogger.debug("Possible factory territories: " + purchaseFactoryTerritories);

    // Remove any territories that don't have local land superiority
    if (!hasExtraPUs || isForSlots) {
      purchaseFactoryTerritories.removeIf(
          t ->
              !ProBattleUtils.territoryHasLocalLandSuperiority(
                  proData, t, ProBattleUtils.MEDIUM_RANGE, player, purchaseTerritories));
      ProLogger.debug(
          "Possible factory territories that have land superiority: " + purchaseFactoryTerritories);
    }

    // Find strategic value for each territory
    final Map<Territory, Double> territoryValueMap =
        ProTerritoryValueUtils.findTerritoryValues(
            proData, player, territoriesThatCantBeHeld, List.of(), purchaseFactoryTerritories);
    double maxValue = 0.0;
    Territory maxTerritory = null;
    for (final Territory t : purchaseFactoryTerritories) {
      final int production =
          TerritoryAttachment.get(t).map(TerritoryAttachment::getProduction).orElse(0);
      final double value = territoryValueMap.get(t) * production + 0.1 * production;
      final boolean isAdjacentToSea =
          Matches.territoryHasNeighborMatching(data.getMap(), Matches.territoryIsWater()).test(t);
      final Set<Territory> nearbyLandTerritories =
          data.getMap().getNeighbors(t, 9, ProMatches.territoryCanMoveLandUnits(player, false));
      final int numNearbyEnemyTerritories =
          CollectionUtils.countMatches(nearbyLandTerritories, Matches.isTerritoryEnemy(player));
      ProLogger.trace(
          t
              + ", strategic value="
              + territoryValueMap.get(t)
              + ", value="
              + value
              + ", numNearbyEnemyTerritories="
              + numNearbyEnemyTerritories);
      final boolean isUseful =
          isForSlots
              ? isFrontThatNeedsSlots(t, purchaseTerritories)
              : (numNearbyEnemyTerritories >= 4 && territoryValueMap.get(t) >= 1)
                  || (isAdjacentToSea && hasExtraPUs);
      if (value > maxValue && isUseful) {
        maxValue = value;
        maxTerritory = t;
      }
    }
    ProLogger.debug("Try to purchase factory for territory: " + maxTerritory);

    // Determine whether to purchase factory
    if (maxTerritory != null) {

      // Find most expensive placed land unit to consider removing for a factory
      ProPurchaseOption maxPlacedOption = null;
      ProPlaceTerritory maxPlacedTerritory = null;
      Unit maxPlacedUnit = null;
      for (final ProPlaceTerritory placeTerritory : prioritizedLandTerritories) {
        for (final Unit u : findBoughtUnits(placeTerritory.getPlaceUnits())) {
          for (final ProPurchaseOption ppo : purchaseOptions.getLandOptions()) {
            if (u.getType().equals(ppo.getUnitType())
                && ppo.getQuantity() == 1
                && (maxPlacedOption == null || ppo.getCost() >= maxPlacedOption.getCost())) {
              maxPlacedOption = ppo;
              maxPlacedTerritory = placeTerritory;
              maxPlacedUnit = u;
            }
          }
        }
      }

      // Pay for the whole factory rather than give up a unit its territory needs
      if (isForSlots && maxPlacedUnit != null) {
        final List<Unit> defenders = defendersIncludingBought(maxPlacedTerritory);
        defenders.remove(maxPlacedUnit);
        if (!holds(maxPlacedTerritory.getTerritory(), defenders)) {
          maxPlacedOption = null;
          maxPlacedTerritory = null;
          maxPlacedUnit = null;
        }
      }

      // Determine units that can be produced in this territory
      final List<ProPurchaseOption> purchaseOptionsForTerritory =
          ProPurchaseValidationUtils.findPurchaseOptionsForTerritory(
              proData, player, purchaseOptions.getFactoryOptions(), maxTerritory, isBid);
      resourceTracker.removeTempPurchase(maxPlacedOption);
      removeInvalidPurchaseOptions(
          purchaseOptionsForTerritory, 0, List.of(), purchaseTerritories, 1, maxTerritory);
      resourceTracker.clearTempPurchases();

      // Determine most expensive factory option (currently doesn't buy mobile factories)
      ProPurchaseOption bestFactoryOption = null;
      double maxFactoryEfficiency = 0;
      for (final ProPurchaseOption ppo : purchaseOptionsForTerritory) {
        if (ppo.getMovement() == 0 && ppo.getCost() > maxFactoryEfficiency) {
          bestFactoryOption = ppo;
          maxFactoryEfficiency = ppo.getCost();
        }
      }

      // Check if there are enough PUs to buy a factory
      if (bestFactoryOption != null) {
        ProLogger.debug("Best factory unit: " + bestFactoryOption.getUnitType().getName());
        final ProPurchaseTerritory factoryPurchaseTerritory =
            new ProPurchaseTerritory(maxTerritory, data, player, 0);
        factoryPurchaseTerritories.put(maxTerritory, factoryPurchaseTerritory);
        for (final ProPlaceTerritory ppt : factoryPurchaseTerritory.getCanPlaceTerritories()) {
          if (ppt.getTerritory().equals(maxTerritory)) {
            final List<Unit> factory = bestFactoryOption.createTempUnits();
            addUnitsToPlace(ppt, factory);
            if (resourceTracker.hasEnough(bestFactoryOption)) {
              resourceTracker.purchase(bestFactoryOption);
              ProLogger.debug(maxTerritory + ", placedFactory=" + factory);
            } else {
              resourceTracker.purchase(bestFactoryOption);
              resourceTracker.removePurchase(maxPlacedOption);
              if (maxPlacedTerritory != null) {
                maxPlacedTerritory.getPlaceUnits().remove(maxPlacedUnit);
              }
              ProLogger.debug(
                  maxTerritory + ", placedFactory=" + factory + ", removedUnit=" + maxPlacedUnit);
            }
          }
        }
      }
    }
  }

  /**
   * Whether next turn's income buys at least one unit more than next turn's slots take, at the
   * average cost of the units bought so far: the mix wanted before slots run out. The purchase runs
   * on the simulated end-of-turn board, so factories captured this turn count.
   */
  private boolean slotsKeepLimitingTheBuy(
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories, final int startingPus) {
    final List<Territory> owned = data.getMap().getTerritoriesOwnedBy(player);
    final long nextTurnSlots =
        owned.stream()
            .filter(ProMatches.territoryHasFactoryAndIsOwnedLand(player))
            .filter(t -> purchaseTerritories.containsKey(t) || !fallsBeforeItProduces(t))
            .mapToLong(t -> Math.max(0, ProPurchaseUtils.getUnitProduction(data, t, player)))
            .sum();
    final long income =
        AbstractEndTurnDelegate.getProduction(owned, data)
            + EndTurnDelegate.findNationalObjectiveAndTriggerResources(
                    data.getPlayerList().getPlayerId(player.getName()), data)
                .getInt(data.getResourceList().getResourceOrThrow(Constants.PUS));
    final int units = findBoughtUnits(placedUnits(purchaseTerritories)).size();
    final int spent = startingPus - resourceTracker.getRemainingPUs(data);
    ProLogger.debug(
        units + " units for " + spent + ", next " + nextTurnSlots + " slots for " + income);
    return units == 0 ? nextTurnSlots == 0 : income * units >= spent * (nextTurnSlots + 1);
  }

  private static List<ProPlaceTerritory> landPlaces(
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories) {
    return purchaseTerritories.values().stream()
        .flatMap(ppt -> ppt.getCanPlaceTerritories().stream())
        .filter(place -> !place.getTerritory().isWater())
        .toList();
  }

  /** Whether the enemy can retake a factory taken this turn, where nothing can be placed yet. */
  private boolean fallsBeforeItProduces(final Territory t) {
    final ProTerritory enemyAttack = territoryManager.getEnemyAttackOptions().getMax(t);
    if (enemyAttack == null) {
      return false;
    }
    final Set<Unit> attackers = new HashSet<>(enemyAttack.getMaxUnits());
    attackers.addAll(enemyAttack.getMaxAmphibUnits());
    return calc.estimateDefendBattleResults(
            proData,
            t,
            attackers,
            t.getMatches(Matches.isUnitAllied(player)),
            enemyAttack.getMaxBombardUnits())
        .isHasLandUnitRemaining();
  }

  /**
   * Whether {@code t} borders an enemy, or has more slots than the full factories that are as near
   * to its closest one, and an army fights there that they can't replace soon. Without the army, a
   * factory opens a new front, eg: the UK's in India, which the purchase before the ships decides
   * on.
   */
  private boolean isFrontThatNeedsSlots(
      final Territory t, final Map<Territory, ProPurchaseTerritory> fullFactories) {
    final int distance = ProUtils.getClosestEnemyLandTerritoryDistance(data, player, t);
    if (distance < 1 || (distance > 1 && isBehindFactories(t, distance, fullFactories))) {
      return false;
    }
    final Predicate<Unit> isMyArmy =
        Matches.unitIsOwnedBy(player)
            .and(Matches.unitIsLand())
            .and(Matches.unitIsNotInfrastructure());
    final Set<Territory> front =
        data.getMap()
            .getNeighbors(
                t,
                ProBattleUtils.MEDIUM_RANGE,
                ProMatches.territoryCanMoveLandUnits(player, false));
    front.add(t);
    final int army = front.stream().mapToInt(near -> near.getMatches(isMyArmy).size()).sum();
    final long slots =
        fullFactories.values().stream().mapToLong(ProPurchaseTerritory::getUnitProduction).sum();
    ProLogger.trace(t + ", distance=" + distance + ", army=" + army + ", slots=" + slots);
    return army >= TURNS_TO_REPLACE_AN_ARMY * slots;
  }

  /**
   * Whether the factories that are as near to an enemy {@code distance} from {@code t} have as many
   * slots together as one in {@code t} would, for each such enemy.
   */
  private boolean isBehindFactories(
      final Territory t, final int distance, final Map<Territory, ProPurchaseTerritory> factories) {
    final GameMap map = data.getMap();
    final Predicate<Territory> canMove = ProMatches.territoryCanPotentiallyMoveLandUnits(player);
    final int newSlots =
        TerritoryAttachment.get(t).map(TerritoryAttachment::getProduction).orElse(0);
    return map.getNeighbors(t, distance, canMove).stream()
        .filter(Matches.isTerritoryOwnedByAnyOf(ProUtils.getPotentialEnemyPlayers(player)))
        .allMatch(
            enemy ->
                factories.entrySet().stream()
                        .filter(f -> isWithin(distance, f.getKey(), enemy, canMove))
                        .mapToInt(f -> f.getValue().getUnitProduction())
                        .sum()
                    >= newSlots);
  }

  private boolean isWithin(
      final int distance,
      final Territory from,
      final Territory to,
      final Predicate<Territory> canMove) {
    final int steps = data.getMap().getDistance(from, to, canMove);
    return steps > 0 && steps <= distance;
  }

  private List<ProPlaceTerritory> prioritizeSeaTerritories(
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories) {

    ProLogger.info("Prioritize sea territories");

    final ProOtherMoveOptions enemyAttackOptions = territoryManager.getEnemyAttackOptions();

    // Determine which sea territories can be placed in
    final Set<ProPlaceTerritory> seaPlaceTerritories = new HashSet<>();
    for (final ProPurchaseTerritory ppt : purchaseTerritories.values()) {
      for (final ProPlaceTerritory placeTerritory : ppt.getCanPlaceTerritories()) {
        final Territory t = placeTerritory.getTerritory();
        if (t.isWater() && placeTerritory.getStrategicValue() > 0 && placeTerritory.isCanHold()) {
          seaPlaceTerritories.add(placeTerritory);
        }
      }
    }

    // Calculate value of territory
    ProLogger.debug("Determine sea place value:");
    for (final ProPlaceTerritory placeTerritory : seaPlaceTerritories) {
      final Territory t = placeTerritory.getTerritory();

      // Find number of local naval units
      final List<Unit> units = new ArrayList<>(placeTerritory.getDefendingUnits());
      units.addAll(ProPurchaseUtils.getPlaceUnits(t, purchaseTerritories));
      final List<Unit> myUnits = CollectionUtils.getMatches(units, Matches.unitIsOwnedBy(player));
      final int numMyTransports =
          CollectionUtils.countMatches(myUnits, Matches.unitIsSeaTransport());
      final int numSeaDefenders =
          CollectionUtils.countMatches(units, Matches.unitIsNotSeaTransport());

      // Determine needed defense strength
      int needDefenders = 0;
      if (enemyAttackOptions.getMax(t) != null) {
        final double strengthDifference =
            ProBattleUtils.estimateStrengthDifference(
                t, enemyAttackOptions.getMax(t).getMaxUnits(), units);
        if (strengthDifference > 50) {
          needDefenders = 1;
        }
      }
      final boolean hasLocalNavalSuperiority =
          ProBattleUtils.territoryHasLocalNavalSuperiority(
              proData, calc, t, player, Map.of(), List.of());
      if (!hasLocalNavalSuperiority) {
        needDefenders = 1;
      }

      // Calculate sea value for prioritization
      final double territoryValue =
          ProScoring.seaPurchasePriority(
              placeTerritory.getStrategicValue(),
              numMyTransports,
              numSeaDefenders,
              needDefenders == 1);
      ProLogger.debug(
          t
              + ", value="
              + territoryValue
              + ", strategicValue="
              + placeTerritory.getStrategicValue()
              + ", numMyTransports="
              + numMyTransports
              + ", numSeaDefenders="
              + numSeaDefenders
              + ", needDefenders="
              + needDefenders);
      placeTerritory.setStrategicValue(territoryValue);
    }

    // Sort territories by value
    final List<ProPlaceTerritory> sortedTerritories = new ArrayList<>(seaPlaceTerritories);
    sortedTerritories.sort(
        Comparator.comparingDouble(ProPlaceTerritory::getStrategicValue).reversed());
    ProLogger.debug("Sorted sea territories:");
    for (final ProPlaceTerritory placeTerritory : sortedTerritories) {
      ProLogger.debug(placeTerritory.toString() + " value=" + placeTerritory.getStrategicValue());
    }
    return sortedTerritories;
  }

  /**
   * Deck space the AI can fill with new fighters at {@code t}; negative when carriers there are
   * overbooked.
   */
  private int startingUnusedCarrierCapacity(final Territory t) {
    final List<Unit> owned = t.getMatches(Matches.unitIsOwnedBy(player));
    // Free deck on our own carriers net of our own landed air, as the place delegate counts it. The
    // fallback below clamps to <= 0 so it only reports overbooking, never free deck.
    final int ownFree =
        AirMovementValidator.carrierCapacity(owned, t) - AirMovementValidator.carrierCost(owned);
    if (ownFree > 0) {
      return ownFree;
    }
    return Math.min(0, ProTransportUtils.getUnusedCarrierCapacity(player, t, List.of()));
  }

  // Returns true if we should try to save up resources for a fleet next turn.
  private boolean purchaseSeaAndAmphibUnits(
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final List<ProPlaceTerritory> prioritizedSeaTerritories,
      final ProPurchaseOptionMap purchaseOptions) {
    if (resourceTracker.isEmpty()) {
      return false;
    }
    ProLogger.info("Purchase sea and amphib units with resources: " + resourceTracker);

    final ProOtherMoveOptions enemyAttackOptions = territoryManager.getEnemyAttackOptions();
    boolean boughtUnits = false;
    boolean wantedToBuyUnitsButCouldNotDefendThem = false;

    final Predicate<Territory> canMoveSea = ProMatches.territoryCanMoveSeaUnits(player, false);
    // Loop through prioritized territories and purchase sea units
    for (final ProPlaceTerritory placeTerritory : prioritizedSeaTerritories) {
      final Territory t = placeTerritory.getTerritory();
      ProLogger.debug("Checking sea place for " + t.getName());

      // Find all purchase territories for place territory
      final List<ProPurchaseTerritory> selectedPurchaseTerritories =
          getPurchaseTerritories(placeTerritory, purchaseTerritories);

      // Find local owned units
      final Set<Territory> neighbors = data.getMap().getNeighbors(t, 2, canMoveSea);
      neighbors.add(t);
      final List<Unit> ownedLocalUnits = new ArrayList<>();
      for (final Territory neighbor : neighbors) {
        ownedLocalUnits.addAll(neighbor.getMatches(Matches.unitIsOwnedBy(player)));
      }
      int unusedCarrierCapacity = startingUnusedCarrierCapacity(t);
      int unusedLocalCarrierCapacity =
          ProTransportUtils.getUnusedLocalCarrierCapacity(player, t, List.of());
      ProLogger.trace(
          String.format(
              "%s, unusedCarrierCapacity=%s, unusedLocalCarrierCapacity=%s",
              t, unusedCarrierCapacity, unusedLocalCarrierCapacity));

      // If any enemy attackers then purchase sea defenders until it can be held
      boolean needDestroyer = false;
      ProTerritory maxEnemyAttackTerritory = enemyAttackOptions.getMax(t);
      if (maxEnemyAttackTerritory != null) {
        final Collection<Unit> attackers = maxEnemyAttackTerritory.getMaxUnits();
        // Determine if destroyer is needed
        Predicate<Unit> ownDestroyer = Matches.unitIsOwnedBy(player).and(Matches.unitIsDestroyer());
        if (attackers.stream().anyMatch(Matches.unitHasSubBattleAbilities())
            && t.getUnits().stream().noneMatch(ownDestroyer)) {
          needDestroyer = true;
        }
        ProLogger.trace(
            String.format(
                "%s, needDestroyer=%s, checking defense since has enemy attackers: %s",
                t, needDestroyer, attackers));
        List<Unit> defendingUnits = new ArrayList<>(placeTerritory.getDefendingUnits());
        defendingUnits.addAll(ProPurchaseUtils.getPlaceUnits(t, purchaseTerritories));
        defendingUnits.addAll(waitingFighters(t, unusedCarrierCapacity));
        ProBattleResult result =
            calc.calculateBattleResults(
                proData,
                t,
                attackers,
                defendingUnits,
                maxEnemyAttackTerritory.getMaxBombardUnits());
        final List<Unit> unitsToPlace = new ArrayList<>();
        // No warships are no match, even if only planes threaten the zone: it still needs a fleet.
        // Neither are submarines, which dive and leave the transports to the enemy.
        final boolean warshipsMatch =
            proData.isBeta()
                && defendingUnits.stream()
                    .anyMatch(
                        Matches.unitIsSea()
                            .and(Matches.unitIsNotSeaTransport())
                            .and(Matches.unitCanEvade().negate()))
                && warshipsMatchEnemyWarships(defendingUnits, attackers);
        boolean skippedWarships = false;
        for (final ProPurchaseTerritory purchaseTerritory : selectedPurchaseTerritories) {
          // Check remaining production
          int remainingUnitProduction = purchaseTerritory.getRemainingUnitProduction();
          ProLogger.trace(
              String.format(
                  "%s, purchaseTerritory=%s, remainingUnitProduction=%s",
                  t, purchaseTerritory.getTerritory(), remainingUnitProduction));
          if (remainingUnitProduction <= 0) {
            continue;
          }

          // Determine sea and transport units that can be produced in this territory
          final List<ProPurchaseOption> seaPurchaseOptionsForTerritory =
              ProPurchaseValidationUtils.findPurchaseOptionsForTerritory(
                  proData,
                  player,
                  purchaseOptions.getSeaDefenseOptions(),
                  t,
                  purchaseTerritory.getTerritory(),
                  isBid);
          seaPurchaseOptionsForTerritory.addAll(purchaseOptions.getAirOptions());

          // Purchase enough sea defenders to hold territory
          while (true) {
            final boolean hasOnlyRetreatingSubs =
                Properties.getSubRetreatBeforeBattle(data.getProperties())
                    && !defendingUnits.isEmpty()
                    && defendingUnits.stream().allMatch(Matches.unitCanEvade())
                    && attackers.stream().noneMatch(Matches.unitIsDestroyer());
            // If it can be held then break
            if (!hasOnlyRetreatingSubs
                && (result.getTuvSwing() < -1
                    || result.getWinPercentage() < (100.0 - proData.getWinPercentage()))) {
              break;
            }
            if (warshipsMatch) {
              ProLogger.trace(t + ", own warships match enemy warships, buying no sea defenders");
              skippedWarships = true;
              break;
            }

            // Select purchase option
            removeInvalidPurchaseOptions(
                seaPurchaseOptionsForTerritory,
                remainingUnitProduction,
                unitsToPlace,
                purchaseTerritories,
                0,
                t);
            final Map<ProPurchaseOption, Double> defenseEfficiencies = new HashMap<>();
            for (final ProPurchaseOption ppo : seaPurchaseOptionsForTerritory) {
              defenseEfficiencies.put(
                  ppo,
                  ppo.getSeaDefenseEfficiency(
                      data,
                      ownedLocalUnits,
                      unitsToPlace,
                      needDestroyer,
                      Math.max(
                          0,
                          unusedCarrierCapacity - waitingFighters(t, unusedCarrierCapacity).size()),
                      unusedLocalCarrierCapacity));
            }
            final Optional<ProPurchaseOption> optionalSelectedOption =
                ProPurchaseUtils.randomizePurchaseOption(defenseEfficiencies, "Sea Defense");
            if (optionalSelectedOption.isEmpty()) {
              break;
            }
            final ProPurchaseOption selectedOption = optionalSelectedOption.get();
            if (selectedOption.isDestroyer()) {
              needDestroyer = false;
            }

            // Create new temp defenders
            resourceTracker.tempPurchase(selectedOption);
            remainingUnitProduction -= selectedOption.getQuantity();
            unitsToPlace.addAll(selectedOption.createTempUnits());
            if (selectedOption.isCarrier() || selectedOption.isAir()) {
              unusedCarrierCapacity =
                  ProTransportUtils.getUnusedCarrierCapacity(player, t, unitsToPlace);
              unusedLocalCarrierCapacity =
                  ProTransportUtils.getUnusedLocalCarrierCapacity(player, t, unitsToPlace);
            }
            ProLogger.trace(
                t
                    + ", added sea defender for defense: "
                    + selectedOption.getUnitType().getName()
                    + ", TUVSwing="
                    + result.getTuvSwing()
                    + ", win%="
                    + result.getWinPercentage()
                    + ", unusedCarrierCapacity="
                    + unusedCarrierCapacity
                    + ", unusedLocalCarrierCapacity="
                    + unusedLocalCarrierCapacity);

            // Find current battle result
            defendingUnits = new ArrayList<>(placeTerritory.getDefendingUnits());
            defendingUnits.addAll(ProPurchaseUtils.getPlaceUnits(t, purchaseTerritories));
            defendingUnits.addAll(unitsToPlace);
            defendingUnits.addAll(waitingFighters(t, unusedCarrierCapacity));
            result =
                calc.estimateDefendBattleResults(
                    proData,
                    t,
                    maxEnemyAttackTerritory.getMaxUnits(),
                    defendingUnits,
                    maxEnemyAttackTerritory.getMaxBombardUnits());
          }
        }

        // Check to see if its worth trying to defend the territory
        if (result.getTuvSwing() < 0
            || result.getWinPercentage() < (100.0 - proData.getWinPercentage())) {
          resourceTracker.confirmTempPurchases();
          ProLogger.trace(
              String.format(
                  "%s, placedUnits=%s, TUVSwing=%s, win%%=%s",
                  t, unitsToPlace, result.getTuvSwing(), result.getWinPercentage()));
          addUnitsToPlaceTerritory(placeTerritory, unitsToPlace, purchaseTerritories);
          boughtUnits = true;
        } else {
          resourceTracker.clearTempPurchases();
          setCantHoldPlaceTerritory(placeTerritory, purchaseTerritories);
          ProLogger.trace(
              String.format(
                  "%s, can't defend TUVSwing=%s, win%%=%s, tried to placeDefenders=%s, "
                      + "enemyAttackers=%s, defendingUnits=%s",
                  t,
                  result.getTuvSwing(),
                  result.getWinPercentage(),
                  summarizeUnits(unitsToPlace),
                  summarizeUnits(attackers),
                  summarizeUnits(defendingUnits)));
          // Choosing not to buy warships is no reason to save up for a fleet.
          wantedToBuyUnitsButCouldNotDefendThem |= !skippedWarships;
          continue;
        }
      }

      // TODO: update to use ProBattleUtils method
      // Check to see if local naval superiority
      int landDistance = ProUtils.getClosestEnemyLandTerritoryDistanceOverWater(data, player, t);
      if (landDistance <= 0) {
        landDistance = 10;
      }
      final int enemyDistance = Math.max(3, (landDistance + 1));
      Predicate<Territory> canMoveAir = ProMatches.territoryCanMoveAirUnits(data, player, false);
      final Set<Territory> nearbyTerritories =
          data.getMap().getNeighbors(t, enemyDistance, canMoveAir);
      final List<Territory> nearbyLandTerritories =
          CollectionUtils.getMatches(nearbyTerritories, Matches.territoryIsLand());
      final Set<Territory> nearbyEnemySeaTerritories =
          data.getMap().getNeighbors(t, enemyDistance, Matches.territoryIsWater());
      nearbyEnemySeaTerritories.add(t);
      final int alliedDistance = (enemyDistance + 1) / 2;
      final Set<Territory> nearbyAlliedSeaTerritories =
          data.getMap().getNeighbors(t, alliedDistance, Matches.territoryIsWater());
      nearbyAlliedSeaTerritories.add(t);
      final List<Unit> enemyUnitsInLandTerritories = new ArrayList<>();
      for (final Territory nearbyLandTerritory : nearbyLandTerritories) {
        enemyUnitsInLandTerritories.addAll(
            nearbyLandTerritory.getMatches(ProMatches.unitIsEnemyAir(player)));
      }
      final Predicate<Unit> enemyNonLandUnit = ProMatches.unitIsEnemyNotLand(player);
      final List<Unit> enemyUnitsInSeaTerritories = new ArrayList<>();
      for (final Territory nearbySeaTerritory : nearbyEnemySeaTerritories) {
        final List<Unit> enemySeaUnits = nearbySeaTerritory.getMatches(enemyNonLandUnit);
        if (enemySeaUnits.isEmpty()) {
          continue;
        }
        final Optional<Route> optionalRoute =
            data.getMap()
                .getRouteForUnits(
                    t,
                    nearbySeaTerritory,
                    Matches.territoryIsWater(),
                    enemySeaUnits,
                    enemySeaUnits.getFirst().getOwner());
        if (optionalRoute.isEmpty()) {
          continue;
        }
        final int routeLength = optionalRoute.get().numberOfSteps();
        if (routeLength <= enemyDistance) {
          enemyUnitsInSeaTerritories.addAll(enemySeaUnits);
        }
      }
      final List<Unit> myUnitsInSeaTerritories = new ArrayList<>();
      for (final Territory nearbySeaTerritory : nearbyAlliedSeaTerritories) {
        myUnitsInSeaTerritories.addAll(
            nearbySeaTerritory.getMatches(ProMatches.unitIsOwnedNotLand(player)));
        myUnitsInSeaTerritories.addAll(
            ProPurchaseUtils.getPlaceUnits(nearbySeaTerritory, purchaseTerritories));
      }

      // Check if destroyer is needed
      final int numEnemySubs =
          CollectionUtils.countMatches(
              enemyUnitsInSeaTerritories, Matches.unitHasSubBattleAbilities());
      final int numMyDestroyers =
          CollectionUtils.countMatches(myUnitsInSeaTerritories, Matches.unitIsDestroyer());
      if (numEnemySubs > 2 * numMyDestroyers) {
        needDestroyer = true;
      }
      ProLogger.trace(
          t
              + ", enemyDistance="
              + enemyDistance
              + ", alliedDistance="
              + alliedDistance
              + ", enemyAirUnits="
              + summarizeUnits(enemyUnitsInLandTerritories)
              + ", enemySeaUnits="
              + summarizeUnits(enemyUnitsInSeaTerritories)
              + ", mySeaUnits="
              + summarizeUnits(myUnitsInSeaTerritories)
              + ", needDestroyer="
              + needDestroyer);

      final List<Unit> alliedUnitsInSeaTerritories = new ArrayList<>(myUnitsInSeaTerritories);
      for (final Territory nearbySeaTerritory : nearbyAlliedSeaTerritories) {
        alliedUnitsInSeaTerritories.addAll(
            nearbySeaTerritory.getMatches(ProMatches.unitIsAlliedNotOwned(player)));
      }
      final boolean warshipsMatch =
          proData.isBeta()
              && warshipsMatchEnemyWarships(
                  alliedUnitsInSeaTerritories, enemyUnitsInSeaTerritories);

      // Purchase naval defenders until I have local naval superiority
      final List<Unit> unitsToPlace = new ArrayList<>();
      for (final ProPurchaseTerritory purchaseTerritory : selectedPurchaseTerritories) {

        // Check remaining production
        int remainingUnitProduction = purchaseTerritory.getRemainingUnitProduction();
        ProLogger.trace(
            t
                + ", purchaseTerritory="
                + purchaseTerritory.getTerritory()
                + ", remainingUnitProduction="
                + remainingUnitProduction);
        if (remainingUnitProduction <= 0) {
          continue;
        }

        // Determine sea and transport units that can be produced in this territory
        final List<ProPurchaseOption> seaPurchaseOptionsForTerritory =
            ProPurchaseValidationUtils.findPurchaseOptionsForTerritory(
                proData,
                player,
                purchaseOptions.getSeaDefenseOptions(),
                t,
                purchaseTerritory.getTerritory(),
                isBid);
        seaPurchaseOptionsForTerritory.addAll(purchaseOptions.getAirOptions());
        while (true) {

          // If I have naval attack/defense superiority then break
          if (ProBattleUtils.territoryHasLocalNavalSuperiority(
              proData, calc, t, player, purchaseTerritories, unitsToPlace)) {
            break;
          }
          if (warshipsMatch) {
            ProLogger.trace(t + ", own warships match enemy warships, buying no more warships");
            break;
          }

          // Select purchase option
          removeInvalidPurchaseOptions(
              seaPurchaseOptionsForTerritory,
              remainingUnitProduction,
              unitsToPlace,
              purchaseTerritories,
              0,
              t);
          final Map<ProPurchaseOption, Double> defenseEfficiencies = new HashMap<>();
          for (final ProPurchaseOption ppo : seaPurchaseOptionsForTerritory) {
            defenseEfficiencies.put(
                ppo,
                ppo.getSeaDefenseEfficiency(
                    data,
                    ownedLocalUnits,
                    unitsToPlace,
                    needDestroyer,
                    unusedCarrierCapacity,
                    unusedLocalCarrierCapacity));
          }
          final Optional<ProPurchaseOption> optionalSelectedOption =
              ProPurchaseUtils.randomizePurchaseOption(defenseEfficiencies, "Sea Defense");
          if (optionalSelectedOption.isEmpty()) {
            break;
          }
          final ProPurchaseOption selectedOption = optionalSelectedOption.get();
          if (selectedOption.isDestroyer()) {
            needDestroyer = false;
          }

          // Create new temp units
          resourceTracker.purchase(selectedOption);
          remainingUnitProduction -= selectedOption.getQuantity();
          unitsToPlace.addAll(selectedOption.createTempUnits());
          if (selectedOption.isCarrier() || selectedOption.isAir()) {
            unusedCarrierCapacity =
                ProTransportUtils.getUnusedCarrierCapacity(player, t, unitsToPlace);
            unusedLocalCarrierCapacity =
                ProTransportUtils.getUnusedLocalCarrierCapacity(player, t, unitsToPlace);
          }
          ProLogger.trace(
              String.format(
                  "%s, added sea defender for naval superiority: %s, "
                      + "unusedCarrierCapacity=%s, unusedLocalCarrierCapacity=%s",
                  t,
                  selectedOption.getUnitType().getName(),
                  unusedCarrierCapacity,
                  unusedLocalCarrierCapacity));
        }
      }

      // Add sea defender units to place territory
      if (!unitsToPlace.isEmpty()) {
        addUnitsToPlaceTerritory(placeTerritory, unitsToPlace, purchaseTerritories);
        boughtUnits = true;
      }

      // Loop through adjacent purchase territories and purchase transport/amphib units
      final int distance =
          ProTransportUtils.findMaxMovementForTransports(purchaseOptions.getSeaTransportOptions());
      final Set<Territory> territoriesToCheck = new HashSet<>();
      for (final ProPurchaseTerritory purchaseTerritory : selectedPurchaseTerritories) {
        final Territory landTerritory = purchaseTerritory.getTerritory();
        final Set<Territory> seaTerritories =
            data.getMap().getNeighbors(landTerritory, distance, canMoveSea);
        for (final Territory seaTerritory : seaTerritories) {
          territoriesToCheck.addAll(data.getMap().getNeighbors(seaTerritory, distance));
        }
        final Set<Territory> landNeighbors =
            data.getMap().getNeighbors(t, Matches.territoryIsLand());
        territoriesToCheck.addAll(landNeighbors);
      }
      final Map<Territory, Double> territoryValueMap =
          ProTerritoryValueUtils.findTerritoryValues(
              proData, player, List.of(), List.of(), territoriesToCheck);
      ProLogger.trace(t + ", transportMovement=" + distance);
      for (final ProPurchaseTerritory purchaseTerritory : selectedPurchaseTerritories) {
        final Territory landTerritory = purchaseTerritory.getTerritory();

        // Check if territory can produce units and has remaining production
        int remainingUnitProduction = purchaseTerritory.getRemainingUnitProduction();
        ProLogger.trace(
            String.format(
                "%s, purchaseTerritory=%s, remainingUnitProduction=%s",
                t, landTerritory, remainingUnitProduction));
        if (remainingUnitProduction <= 0) {
          continue;
        }

        // Find local owned units
        final List<Unit> ownedLocalAmphibUnits =
            landTerritory.getMatches(Matches.unitIsOwnedBy(player));

        // Determine sea and transport units that can be produced in this territory
        final List<ProPurchaseOption> seaTransportPurchaseOptionsForTerritory =
            ProPurchaseValidationUtils.findPurchaseOptionsForTerritory(
                proData, player, purchaseOptions.getSeaTransportOptions(), t, landTerritory, isBid);
        final List<ProPurchaseOption> amphibPurchaseOptionsForTerritory =
            ProPurchaseValidationUtils.findPurchaseOptionsForTerritory(
                proData, player, purchaseOptions.getLandOptions(), landTerritory, isBid);
        // Units that can't be shipped, or take up no room, are not cargo
        amphibPurchaseOptionsForTerritory.removeIf(ppo -> ppo.getTransportCost() <= 0);

        // Find transports that need loaded and units to ignore that are already paired up
        final List<Unit> transportsThatNeedUnits = new ArrayList<>();
        final Set<Unit> potentialUnitsToLoad = new HashSet<>();
        final Set<Territory> seaTerritories =
            data.getMap().getNeighbors(landTerritory, distance, canMoveSea);
        for (final Territory seaTerritory : seaTerritories) {
          final List<Unit> unitsInTerritory =
              ProPurchaseUtils.getPlaceUnits(seaTerritory, purchaseTerritories);
          unitsInTerritory.addAll(seaTerritory.getUnits());
          final List<Unit> transports =
              CollectionUtils.getMatches(unitsInTerritory, ProMatches.unitIsOwnedTransport(player));
          for (final Unit transport : transports) {
            transportsThatNeedUnits.add(transport);
            final Set<Territory> territoriesToLoadFrom =
                new HashSet<>(data.getMap().getNeighbors(seaTerritory, distance));
            territoriesToLoadFrom.removeIf(
                potentialTerritory ->
                    potentialTerritory.isWater()
                        || territoryValueMap.get(potentialTerritory) > 0.25);
            final List<Unit> units =
                ProTransportUtils.getUnitsToTransportFromTerritories(
                    player,
                    transport,
                    territoriesToLoadFrom,
                    potentialUnitsToLoad,
                    ProMatches.unitIsOwnedCombatTransportableUnit(player));
            potentialUnitsToLoad.addAll(units);
          }
        }

        // Determine whether transports, amphib units, or both are needed
        for (final Territory neighbor : data.getMap().getNeighbors(t, Matches.territoryIsLand())) {
          if (territoryValueMap.get(neighbor) <= 0.25) {
            final List<Unit> unitsInTerritory = new ArrayList<>(neighbor.getUnits());
            unitsInTerritory.addAll(ProPurchaseUtils.getPlaceUnits(neighbor, purchaseTerritories));
            potentialUnitsToLoad.addAll(
                CollectionUtils.getMatches(
                    unitsInTerritory, ProMatches.unitIsOwnedCombatTransportableUnit(player)));
          }
        }
        ProLogger.trace(
            String.format(
                "%s, potentialUnitsToLoad=%s,  transportsThatNeedUnits=%s",
                t, summarizeUnits(potentialUnitsToLoad), summarizeUnits(transportsThatNeedUnits)));

        // Purchase transports and amphib units
        final List<Unit> amphibUnitsToPlace = new ArrayList<>();
        final List<Unit> transportUnitsToPlace = new ArrayList<>();
        while (true) {
          if (!transportsThatNeedUnits.isEmpty()) {
            // Get next empty transport and find its capacity
            final Unit transport = transportsThatNeedUnits.getFirst();
            int transportCapacity = transport.getUnitAttachment().getTransportCapacity();

            // Find any existing units that can be transported
            final List<Unit> selectedUnits =
                ProTransportUtils.selectUnitsToTransportFromList(
                    transport, new ArrayList<>(potentialUnitsToLoad));
            if (!selectedUnits.isEmpty()) {
              potentialUnitsToLoad.removeAll(selectedUnits);
              transportCapacity -= ProTransportUtils.findUnitsTransportCost(selectedUnits);
            }

            // Purchase units until transport is full
            while (transportCapacity > 0) {
              // Select amphib purchase option and add units
              removeInvalidPurchaseOptions(
                  amphibPurchaseOptionsForTerritory,
                  remainingUnitProduction,
                  amphibUnitsToPlace,
                  purchaseTerritories,
                  0,
                  t);
              final Map<ProPurchaseOption, Double> amphibEfficiencies = new HashMap<>();
              for (final ProPurchaseOption ppo : amphibPurchaseOptionsForTerritory) {
                if (ppo.getTransportCost() <= transportCapacity) {
                  amphibEfficiencies.put(
                      ppo,
                      ppo.getAmphibEfficiency(data, ownedLocalAmphibUnits, amphibUnitsToPlace));
                }
              }
              final Optional<ProPurchaseOption> optionalSelectedOption =
                  ProPurchaseUtils.randomizePurchaseOption(amphibEfficiencies, "Amphib");
              if (optionalSelectedOption.isEmpty()) {
                break;
              }
              final ProPurchaseOption ppo = optionalSelectedOption.get();

              // Add amphib unit
              amphibUnitsToPlace.addAll(ppo.createTempUnits());
              resourceTracker.purchase(ppo);
              remainingUnitProduction -= ppo.getQuantity();
              transportCapacity -= ppo.getTransportCost();
              ProLogger.trace("Selected unit=" + ppo.getUnitType().getName());
            }
            transportsThatNeedUnits.remove(transport);
          } else {
            if (proData.isBeta()
                && !transportUnitsToPlace.isEmpty()
                && potentialUnitsToLoad.isEmpty()) {
              // Hard Beta buys another transport only for units already waiting at the coast.
              // With none left, the rest of the production buys land units to wait for the
              // transports, rather than pairing every new transport with fresh cargo.
              purchaseWaitingCargo(
                  purchaseTerritories,
                  amphibPurchaseOptionsForTerritory,
                  ownedLocalAmphibUnits,
                  amphibUnitsToPlace,
                  remainingUnitProduction,
                  t);
              break;
            }
            // Select purchase option
            removeInvalidPurchaseOptions(
                seaTransportPurchaseOptionsForTerritory,
                remainingUnitProduction,
                transportUnitsToPlace,
                purchaseTerritories,
                0,
                t);
            ProPurchaseValidationUtils.removeInvalidPurchaseOptions(
                proData,
                player,
                startOfTurnData,
                amphibPurchaseOptionsForTerritory,
                resourceTracker,
                remainingUnitProduction,
                amphibUnitsToPlace,
                purchaseTerritories,
                0,
                t);
            final Map<ProPurchaseOption, Double> transportEfficiencies = new HashMap<>();
            for (final ProPurchaseOption ppo : seaTransportPurchaseOptionsForTerritory) {
              final int capacity = ppo.getUnitType().getUnitAttachment().getTransportCapacity();
              if (anyFitsOn(ppo, amphibPurchaseOptionsForTerritory)
                  || potentialUnitsToLoad.stream()
                      .anyMatch(u -> u.getUnitAttachment().getTransportCost() <= capacity)) {
                transportEfficiencies.put(ppo, ppo.getTransportEfficiencyRatio());
              }
            }
            final Optional<ProPurchaseOption> optionalSelectedOption =
                ProPurchaseUtils.randomizePurchaseOption(transportEfficiencies, "Sea Transport");
            if (optionalSelectedOption.isEmpty()) {
              break;
            }
            final ProPurchaseOption ppo = optionalSelectedOption.get();

            // Add transports
            final List<Unit> transports = ppo.createTempUnits();
            transportUnitsToPlace.addAll(transports);
            resourceTracker.purchase(ppo);
            remainingUnitProduction -= ppo.getQuantity();
            transportsThatNeedUnits.addAll(transports);
            ProLogger.trace(
                "Selected unit="
                    + ppo.getUnitType().getName()
                    + ", potentialUnitsToLoad="
                    + potentialUnitsToLoad
                    + ", transportsThatNeedUnits="
                    + transportsThatNeedUnits);
          }
        }

        // Add transport units to sea place territory and amphib units to land place territory
        if (!amphibUnitsToPlace.isEmpty() || !transportUnitsToPlace.isEmpty()) {
          for (final ProPlaceTerritory ppt : purchaseTerritory.getCanPlaceTerritories()) {
            if (landTerritory.equals(ppt.getTerritory())) {
              addUnitsToPlace(ppt, amphibUnitsToPlace);
            } else if (placeTerritory.equals(ppt)) {
              addUnitsToPlace(ppt, transportUnitsToPlace);
            }
          }
          boughtUnits = true;
        }
        ProLogger.trace(
            String.format(
                "%s, purchaseTerritory=%s, transportUnitsToPlace=%s, amphibUnitsToPlace=%s",
                t, landTerritory, transportUnitsToPlace, amphibUnitsToPlace));
      }
    }

    // If we wanted to buy a fleet, but didn't because it couldn't be defended, check if we should
    // save up for one. If so, check if we should save up.
    return !boughtUnits
        && wantedToBuyUnitsButCouldNotDefendThem
        && shouldSaveUpForAFleet(purchaseOptions, purchaseTerritories);
  }

  /** Buys land units at a coastal factory to wait for transports. */
  private void purchaseWaitingCargo(
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final List<ProPurchaseOption> amphibPurchaseOptions,
      final List<Unit> ownedLocalAmphibUnits,
      final List<Unit> amphibUnitsToPlace,
      final int remainingUnitProduction,
      final Territory seaTerritory) {
    int remaining = remainingUnitProduction;
    boolean pickFodder = true;
    while (remaining > 0) {
      removeInvalidPurchaseOptions(
          amphibPurchaseOptions,
          remaining,
          amphibUnitsToPlace,
          purchaseTerritories,
          0,
          seaTerritory);
      // Alternate the cheapest-to-ship unit with the best overseas attacker (a transport load).
      final int minTransportCost =
          amphibPurchaseOptions.stream()
              .mapToInt(ProPurchaseOption::getTransportCost)
              .min()
              .orElse(0);
      final Map<ProPurchaseOption, Double> amphibEfficiencies = new HashMap<>();
      for (final ProPurchaseOption ppo : amphibPurchaseOptions) {
        if (pickFodder != (ppo.getTransportCost() == minTransportCost)) {
          continue;
        }
        amphibEfficiencies.put(
            ppo,
            pickFodder
                ? ppo.getFodderEfficiency(
                    OVERSEAS_DISTANCE, data, ownedLocalAmphibUnits, amphibUnitsToPlace)
                : ppo.getAttackEfficiency(
                    OVERSEAS_DISTANCE, data, ownedLocalAmphibUnits, amphibUnitsToPlace));
      }
      if (amphibEfficiencies.isEmpty()) {
        for (final ProPurchaseOption ppo : amphibPurchaseOptions) {
          amphibEfficiencies.put(
              ppo, ppo.getAmphibEfficiency(data, ownedLocalAmphibUnits, amphibUnitsToPlace));
        }
      }
      pickFodder = !pickFodder;
      final Optional<ProPurchaseOption> selected =
          ProPurchaseUtils.randomizePurchaseOption(amphibEfficiencies, "Waiting cargo");
      if (selected.isEmpty()) {
        break;
      }
      amphibUnitsToPlace.addAll(selected.get().createTempUnits());
      resourceTracker.purchase(selected.get());
      remaining -= selected.get().getQuantity();
      ProLogger.trace("Selected waiting cargo unit=" + selected.get().getUnitType().getName());
    }
  }

  /** Beta only; see {@link #findWaitingFighters}. */
  private List<Unit> waitingFighters(final Territory sea, final int freeDeck) {
    return proData.isBeta() ? findWaitingFighters(data, player, sea, freeDeck) : List.of();
  }

  /**
   * Own fighters on land within two steps of {@code sea} that fit on the free carrier deck there:
   * they join a fleet that has the deck for them, so waiting air counts toward a safe fleet.
   */
  static List<Unit> findWaitingFighters(
      final GameData data, final GamePlayer player, final Territory sea, final int freeDeck) {
    if (freeDeck <= 0) {
      return List.of();
    }
    final List<Unit> waiting = new ArrayList<>();
    for (final Territory neighbor : data.getMap().getNeighbors(sea, 2)) {
      if (!neighbor.isWater()) {
        waiting.addAll(
            neighbor.getMatches(Matches.unitIsOwnedBy(player).and(Matches.unitCanLandOnCarrier())));
      }
    }
    return waiting.subList(0, Math.min(freeDeck, waiting.size()));
  }

  /** True when own and allied warships in {@code myUnits} are worth at least the enemy's. */
  private boolean warshipsMatchEnemyWarships(
      final Collection<Unit> myUnits, final Collection<Unit> enemyUnits) {
    final Predicate<Unit> warship = Matches.unitIsSea().and(Matches.unitIsNotSeaTransport());
    final Predicate<Unit> enemyWarship = warship.and(Matches.enemyUnit(player));
    final Predicate<Unit> friendlyWarship = warship.and(Matches.isUnitAllied(player));
    final double friendly =
        TuvUtils.getTuv(
            CollectionUtils.getMatches(myUnits, friendlyWarship), proData.getUnitValueMap());
    final double enemy =
        TuvUtils.getTuv(
            CollectionUtils.getMatches(enemyUnits, enemyWarship), proData.getUnitValueMap());
    return friendly >= enemy;
  }

  private void purchaseUnitsWithRemainingProduction(
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final List<ProPurchaseOption> landPurchaseOptions,
      final List<ProPurchaseOption> airPurchaseOptions) {

    if (resourceTracker.isEmpty()) {
      return;
    }
    ProLogger.info(
        "Purchase units in territories with remaining production with resources: "
            + resourceTracker);

    // Get all safe/unsafe land place territories with remaining production
    final List<ProPlaceTerritory> prioritizedLandTerritories = new ArrayList<>();
    final List<ProPlaceTerritory> prioritizedCantHoldLandTerritories = new ArrayList<>();
    for (final ProPurchaseTerritory ppt : purchaseTerritories.values()) {
      for (final ProPlaceTerritory placeTerritory : ppt.getCanPlaceTerritories()) {
        final Territory t = placeTerritory.getTerritory();
        if (!t.isWater()
            && placeTerritory.isCanHold()
            && purchaseTerritories.get(t).getRemainingUnitProduction() > 0) {
          prioritizedLandTerritories.add(placeTerritory);
        } else if (!t.isWater() && purchaseTerritories.get(t).getRemainingUnitProduction() > 0) {
          prioritizedCantHoldLandTerritories.add(placeTerritory);
        }
      }
    }

    // Sort territories by value
    prioritizedLandTerritories.sort(
        Comparator.comparingDouble(ProPlaceTerritory::getStrategicValue).reversed());
    ProLogger.debug(
        "Sorted land territories with remaining production: " + prioritizedLandTerritories);

    // Loop through territories and purchase long range attack units
    for (final ProPlaceTerritory placeTerritory : prioritizedLandTerritories) {
      final Territory t = placeTerritory.getTerritory();
      ProLogger.debug("Checking territory: " + t);

      // Determine units that can be produced in this territory
      final List<ProPurchaseOption> airAndLandPurchaseOptions = new ArrayList<>(airPurchaseOptions);
      airAndLandPurchaseOptions.addAll(landPurchaseOptions);
      final List<ProPurchaseOption> purchaseOptionsForTerritory =
          ProPurchaseValidationUtils.findPurchaseOptionsForTerritory(
              proData, player, airAndLandPurchaseOptions, t, isBid);

      final boolean overseasOnly = proData.isBeta() && !canReachEnemyByLand(Set.of(t));

      // Purchase long range attack units for any remaining production
      int remainingUnitProduction = purchaseTerritories.get(t).getRemainingUnitProduction();
      while (true) {
        // Remove options that cost too much PUs or production
        removeInvalidPurchaseOptions(
            purchaseOptionsForTerritory,
            remainingUnitProduction,
            List.of(),
            purchaseTerritories,
            0,
            t);
        if (purchaseOptionsForTerritory.isEmpty()) {
          break;
        }

        // Beta fills the slots with hit points, leaving the PUs left for the upgrade pass. Where
        // land units can't walk to an enemy, carrier fighters come first, and planes against a
        // fleet that keeps new ships out replace troops that no transport could fetch.
        final ProPurchaseOption bestAttackOption;
        if (proData.isBeta()) {
          final int fighterRoom =
              overseasOnly ? carrierFighterRoom(data, player, placedUnits(purchaseTerritories)) : 0;
          bestAttackOption =
              bestCarrierFighter(purchaseOptionsForTerritory, fighterRoom)
                  .or(
                      () ->
                          overseasOnly
                                  && hasStrandedTroops(
                                      t,
                                      purchaseTerritories,
                                      player.getResources().getQuantity(Constants.PUS))
                              ? planeAgainstFleetInReach(
                                  purchaseTerritories.get(t),
                                  purchaseTerritories,
                                  purchaseOptionsForTerritory)
                              : mostHitPointsPerPu(purchaseOptionsForTerritory))
                  .orElse(null);
        } else {
          bestAttackOption = bestLongRangeAttackOption(purchaseOptionsForTerritory);
        }
        if (bestAttackOption == null) {
          break;
        }

        // Purchase unit
        resourceTracker.purchase(bestAttackOption);
        remainingUnitProduction -= bestAttackOption.getQuantity();
        addUnitsToPlace(placeTerritory, bestAttackOption.createTempUnits());
      }
    }

    // Sort territories by value
    prioritizedCantHoldLandTerritories.sort(
        Comparator.comparingDouble(ProPlaceTerritory::getDefenseValue).reversed());
    ProLogger.debug(
        "Sorted can't hold land territories with remaining production: "
            + prioritizedCantHoldLandTerritories);

    // Loop through territories and purchase defense units
    for (final ProPlaceTerritory placeTerritory : prioritizedCantHoldLandTerritories) {
      final Territory t = placeTerritory.getTerritory();
      ProLogger.debug("Checking territory: " + t);

      // Find local owned units
      final List<Unit> ownedLocalUnits = t.getMatches(Matches.unitIsOwnedBy(player));

      // Determine units that can be produced in this territory
      final List<ProPurchaseOption> airAndLandPurchaseOptions = new ArrayList<>(airPurchaseOptions);
      airAndLandPurchaseOptions.addAll(landPurchaseOptions);
      final List<ProPurchaseOption> purchaseOptionsForTerritory =
          ProPurchaseValidationUtils.findPurchaseOptionsForTerritory(
              proData, player, airAndLandPurchaseOptions, t, isBid);

      // Purchase defense units for any remaining production
      int remainingUnitProduction = purchaseTerritories.get(t).getRemainingUnitProduction();
      while (true) {
        // Select purchase option
        removeInvalidPurchaseOptions(
            purchaseOptionsForTerritory,
            remainingUnitProduction,
            List.of(),
            purchaseTerritories,
            0,
            t);
        final Map<ProPurchaseOption, Double> defenseEfficiencies = new HashMap<>();
        for (final ProPurchaseOption ppo : purchaseOptionsForTerritory) {
          defenseEfficiencies.put(
              ppo,
              Math.pow(ppo.getCost(), 2)
                  * (proData.isBeta()
                      ? ppo.getDefenseEfficiencyWithoutAttackSupport(
                          1, data, ownedLocalUnits, placeTerritory.getPlaceUnits())
                      : ppo.getDefenseEfficiency(
                          1, data, ownedLocalUnits, placeTerritory.getPlaceUnits())));
        }
        final Optional<ProPurchaseOption> optionalSelectedOption =
            ProPurchaseUtils.randomizePurchaseOption(defenseEfficiencies, "Defense");
        if (optionalSelectedOption.isEmpty()) {
          break;
        }
        final ProPurchaseOption selectedOption = optionalSelectedOption.get();

        // Purchase unit
        resourceTracker.purchase(selectedOption);
        remainingUnitProduction -= selectedOption.getQuantity();
        addUnitsToPlace(placeTerritory, selectedOption.createTempUnits());
      }
    }
  }

  /**
   * The air option with the most attack per PU, while an enemy fleet keeps new ships out of the
   * waters of {@code factory} and my planes in range don't clearly beat that fleet in those waters
   * yet. Empty when the ships that next turn's PUs buy would hold.
   */
  private Optional<ProPurchaseOption> planeAgainstFleetInReach(
      final ProPurchaseTerritory factory,
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final List<ProPurchaseOption> options) {
    final List<ProPlaceTerritory> waters =
        factory.getCanPlaceTerritories().stream()
            .filter(place -> place.getTerritory().isWater())
            .toList();
    if (waters.stream().anyMatch(place -> place.isCanHold() || nextFleetHolds(place))
        || waters.stream().allMatch(place -> planesBeatFleetIn(place, purchaseTerritories))) {
      return Optional.empty();
    }
    return options.stream()
        .filter(o -> o.isAir() && o.getCost() > 0)
        .max(Comparator.comparingDouble(o -> o.getAttack() / o.getCost()));
  }

  /** Whether my planes would sink the enemy fleet that can sail to {@code place}, if any. */
  private boolean planesBeatFleetIn(
      final ProPlaceTerritory place,
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories) {
    final Territory sea = place.getTerritory();
    final ProTerritory attack = territoryManager.getEnemyAttackOptions().getMax(sea);
    // Bombers fly home, and planes can't hit submarines, so no number of them would win
    final List<Unit> fleet =
        attack == null
            ? List.of()
            : CollectionUtils.getMatches(
                attack.getMaxUnits(),
                Matches.unitIsSea()
                    .or(Matches.unitCanLandOnCarrier())
                    .and(Matches.unitHasSubBattleAbilities().negate()));
    if (fleet.stream().noneMatch(Matches.unitIsSea().and(Matches.unitIsNotSeaTransport()))) {
      return true;
    }
    final Predicate<Territory> canFly = ProMatches.territoryCanMoveAirUnits(data, player, true);
    final List<Unit> planes =
        CollectionUtils.getMatches(placedUnits(purchaseTerritories), Matches.unitIsAir());
    for (final Territory t : data.getMap().getTerritories()) {
      final int distance = data.getMap().getDistance(t, sea, canFly);
      planes.addAll(
          t.getMatches(
              Matches.unitIsOwnedBy(player)
                  .and(Matches.unitIsAir())
                  // One more step to land at the factory
                  .and(
                      u -> distance >= 0 && distance < u.getUnitAttachment().getMovement(player))));
    }
    final double winPercentage =
        calc.calculateBattleResults(proData, sea, planes, fleet, List.of()).getWinPercentage();
    ProLogger.debug(
        String.format(
            "%s, planes=%s against fleet=%s, win%%=%s",
            sea, summarizeUnits(planes), summarizeUnits(fleet), winPercentage));
    return winPercentage >= proData.getWinPercentage();
  }

  /** Whether the PUs left now plus next turn's income buy ships that hold {@code sea}. */
  private boolean nextFleetHolds(final ProPlaceTerritory sea) {
    final ProTerritory attack = territoryManager.getEnemyAttackOptions().getMax(sea.getTerritory());
    if (attack == null) {
      return true;
    }
    final int pus =
        resourceTracker.getRemainingPUs(data) + (int) ProUtils.getPlayerProduction(player, data);
    final List<Unit> fleet = new ArrayList<>(sea.getDefendingUnits());
    fleet.addAll(ProPurchaseUtils.findBestFleet(player, pus, data));
    final ProBattleResult result =
        calc.estimateDefendBattleResults(
            proData, sea.getTerritory(), attack.getMaxUnits(), fleet, attack.getMaxBombardUnits());
    return result.getTuvSwing() < 0 || result.getWinPercentage() < 100 - proData.getWinPercentage();
  }

  /**
   * True when more land units wait at {@code land} than the transports near it can lift, even if
   * {@code pusForTransports} bought more of them.
   */
  private boolean hasStrandedTroops(
      final Territory land,
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final int pusForTransports) {
    final Predicate<Unit> isCargo = ProMatches.unitIsOwnedCombatTransportableUnit(player);
    final List<Unit> cargo = land.getMatches(isCargo);
    cargo.addAll(
        CollectionUtils.getMatches(
            ProPurchaseUtils.getPlaceUnits(land, purchaseTerritories), isCargo));
    int lift =
        proData.getPurchaseOptions().getSeaTransportOptions().stream()
            .filter(option -> option.getCost() > 0)
            .mapToInt(
                option ->
                    pusForTransports
                        / option.getCost()
                        * option.getQuantity()
                        * option.getUnitType().getUnitAttachment().getTransportCapacity())
            .max()
            .orElse(0);
    // The coast and two zones beyond it
    for (final Territory sea :
        data.getMap().getNeighbors(land, 3, ProMatches.territoryCanMoveSeaUnits(player, false))) {
      final List<Unit> units = ProPurchaseUtils.getPlaceUnits(sea, purchaseTerritories);
      units.addAll(sea.getUnits());
      lift +=
          units.stream()
              .filter(ProMatches.unitIsOwnedTransport(player))
              .mapToInt(u -> u.getUnitAttachment().getTransportCapacity())
              .sum();
    }
    return ProTransportUtils.findUnitsTransportCost(cargo) > lift;
  }

  /** Stock Hard's leftover pick: long range attack, preferring air ten times over. */
  private static ProPurchaseOption bestLongRangeAttackOption(
      final List<ProPurchaseOption> options) {
    ProPurchaseOption bestAttackOption = null;
    double maxAttackEfficiency = 0;
    for (final ProPurchaseOption ppo : options) {
      double attackEfficiency = ppo.getAttackEfficiency() * ppo.getMovement() / ppo.getQuantity();
      if (ppo.isAir()) {
        attackEfficiency *= 10;
      }
      if (attackEfficiency > maxAttackEfficiency) {
        bestAttackOption = ppo;
        maxAttackEfficiency = attackEfficiency;
      }
    }
    return bestAttackOption;
  }

  private static List<Unit> placedUnits(
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories) {
    return purchaseTerritories.values().stream()
        .flatMap(ppt -> ppt.getCanPlaceTerritories().stream())
        .flatMap(placeTerritory -> placeTerritory.getPlaceUnits().stream())
        .toList();
  }

  /**
   * How much more carrier cost of fighters my navy can use, up to twice its carrier capacity: half
   * can land on the carriers and half on land near the battle.
   */
  static int carrierFighterRoom(
      final GameData data, final GamePlayer player, final Collection<Unit> bought) {
    int capacity = 0;
    int cost = 0;
    for (final Territory t : data.getMap().getTerritories()) {
      final Collection<Unit> owned = t.getMatches(Matches.unitIsOwnedBy(player));
      capacity += AirMovementValidator.carrierCapacity(owned, t);
      cost += AirMovementValidator.carrierCost(owned);
    }
    for (final Unit unit : bought) {
      capacity += Math.max(0, unit.getUnitAttachment().getCarrierCapacity());
    }
    cost += AirMovementValidator.carrierCost(bought);
    return 2 * capacity - cost;
  }

  /** The carrier-capable air option with the most firepower per PU that fits in {@code room}. */
  static Optional<ProPurchaseOption> bestCarrierFighter(
      final List<ProPurchaseOption> options, final int room) {
    return options.stream()
        .filter(o -> o.isAir() && o.getCost() > 0)
        .filter(o -> o.getCarrierCost() > 0 && o.getCarrierCost() <= room)
        .max(Comparator.comparingDouble(o -> (o.getAttack() + o.getDefense()) / o.getCost()));
  }

  /** The option with the most hit points per PU, ties going to the most firepower per PU. */
  static Optional<ProPurchaseOption> mostHitPointsPerPu(final List<ProPurchaseOption> options) {
    return options.stream()
        .filter(o -> o.getCost() > 0 && o.getHitPoints() > 0)
        .max(
            Comparator.comparingDouble(
                    (ProPurchaseOption o) -> (double) o.getHitPoints() / o.getCost())
                .thenComparingDouble(o -> (o.getAttack() + o.getDefense()) / o.getCost()));
  }

  /**
   * Firepower (attack plus defense) gained per extra PU by replacing a {@code current} unit with an
   * {@code upgrade}, or 0 when the upgrade loses hit points or gains no firepower.
   */
  static double firepowerGainPerPu(
      final ProPurchaseOption upgrade, final ProPurchaseOption current) {
    final double hitPointsLost =
        (double) current.getHitPoints() / current.getQuantity()
            - (double) upgrade.getHitPoints() / upgrade.getQuantity();
    final double gain =
        (upgrade.getAttack() + upgrade.getDefense()) / upgrade.getQuantity()
            - (current.getAttack() + current.getDefense()) / current.getQuantity();
    final double extraCost =
        (double) upgrade.getCost() / upgrade.getQuantity()
            - (double) current.getCost() / current.getQuantity();
    return hitPointsLost > 0 || gain <= 0 || extraCost <= 0 ? 0 : gain / extraCost;
  }

  /**
   * When this turn's purchase has no attack support, gives one such unit to the first stack that
   * lacks it, eg: an artillery in place of an infantry, or of an armour when no PUs are left. When
   * that works nowhere, a stack gives up two units for it, and {@link
   * #upgradeUnitsWithRemainingPUs} spends the change. Returns the type swapped in, if any.
   */
  private Optional<UnitType> addAttackSupport(
      final List<ProPlaceTerritory> prioritizedLandTerritories,
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final ProPurchaseOptionMap purchaseOptions) {
    final List<ProPurchaseOption> cheapestFirst =
        purchaseOptions.getLandOptions().stream()
            .filter(o -> o.getQuantity() == 1 && !o.isConsumesUnits() && !o.isSingleUse())
            .sorted(Comparator.comparingInt(ProPurchaseOption::getCost))
            .toList();
    for (int replaced = 1; replaced <= 2; replaced++) {
      for (final ProPlaceTerritory place : prioritizedLandTerritories) {
        final Optional<UnitType> support =
            swapInAttackSupport(place, replaced, cheapestFirst, purchaseTerritories);
        if (support.isPresent()) {
          return support;
        }
      }
    }
    return Optional.empty();
  }

  /**
   * Replaces {@code replaced} units bought for {@code place} with one attack-support unit. A swap
   * that weakens the defence must leave a territory that holds.
   */
  private Optional<UnitType> swapInAttackSupport(
      final ProPlaceTerritory place,
      final int replaced,
      final List<ProPurchaseOption> options,
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories) {
    final Territory t = place.getTerritory();
    final List<Unit> stack =
        CollectionUtils.getMatches(place.getDefendingUnits(), Matches.unitIsOwnedBy(player));
    stack.addAll(place.getPlaceUnits());
    final List<Unit> allBought = placedUnits(purchaseTerritories);
    for (final ProPurchaseOption current : options) {
      final List<Unit> removed =
          CollectionUtils.getNMatches(
              findBoughtUnits(place.getPlaceUnits()),
              replaced,
              Matches.unitIsOfType(current.getUnitType()));
      if (removed.size() < replaced) {
        continue;
      }
      final List<ProPurchaseOption> supportOptions =
          ProPurchaseValidationUtils.findPurchaseOptionsForTerritory(
              proData, player, options, t, isBid);
      removed.forEach(u -> resourceTracker.removeTempPurchase(current));
      ProPurchaseValidationUtils.removeInvalidPurchaseOptions(
          proData,
          player,
          startOfTurnData,
          supportOptions,
          resourceTracker,
          1,
          List.of(),
          purchaseTerritories,
          0,
          t);
      resourceTracker.clearTempPurchases();
      final Optional<ProPurchaseOption> support =
          supportOptions.stream()
              .filter(o -> isAttackSupportSwap(o, current, replaced, stack, allBought, player))
              .findFirst();
      if (support.isEmpty()) {
        continue;
      }
      final List<Unit> added = support.get().createTempUnits();
      final List<Unit> defenders = new ArrayList<>(place.getDefendingUnits());
      defenders.addAll(place.getPlaceUnits());
      defenders.removeAll(removed);
      defenders.addAll(added);
      final boolean defendsWorse =
          replaced > 1 || support.get().getDefense() < current.getDefense();
      if (defendsWorse && !holds(t, defenders)) {
        continue;
      }
      removed.forEach(u -> resourceTracker.removePurchase(current));
      resourceTracker.purchase(support.get());
      place.getPlaceUnits().removeAll(removed);
      addUnitsToPlace(place, added);
      ProLogger.info(
          String.format(
              "%s: swapped %s for %s as attack support",
              t.getName(), summarizeUnits(removed), summarizeUnits(added)));
      return Optional.of(support.get().getUnitType());
    }
    return Optional.empty();
  }

  /**
   * Whether one {@code support} unit should replace {@code replaced} {@code current} units of
   * {@code stack}: neither the stack nor {@code allBought} has such support, it takes as many hits
   * as one of them, leaves at least {@link #MIN_SUPPORTED_STACK} units to support, and with the
   * bonus it gives the stack attacks better, or as well for fewer PUs.
   */
  static boolean isAttackSupportSwap(
      final ProPurchaseOption support,
      final ProPurchaseOption current,
      final int replaced,
      final Collection<Unit> stack,
      final Collection<Unit> allBought,
      final GamePlayer player) {
    final List<UnitSupportAttachment> rules = attackSupportRules(support.getUnitType(), player);
    final Predicate<UnitType> isSupported =
        type -> rules.stream().anyMatch(rule -> rule.getUnitType().contains(type));
    final boolean hasSupport =
        Stream.concat(stack.stream(), allBought.stream())
            .flatMap(u -> attackSupportRules(u.getType(), player).stream())
            .anyMatch(rule -> rule.getUnitType().stream().anyMatch(isSupported));
    final int left =
        CollectionUtils.countMatches(stack, u -> isSupported.test(u.getType()))
            - (isSupported.test(current.getUnitType()) ? replaced : 0);
    if (hasSupport
        || left < MIN_SUPPORTED_STACK
        || support.getHitPoints() < current.getHitPoints()) {
      return false;
    }
    final int bonus =
        rules.stream().mapToInt(rule -> rule.getBonus() * Math.min(rule.getNumber(), left)).sum();
    final double attackGain = support.getAttack() + bonus - replaced * current.getAttack();
    return attackGain > 0 || (attackGain == 0 && support.getCost() < replaced * current.getCost());
  }

  private static List<UnitSupportAttachment> attackSupportRules(
      final UnitType unitType, final GamePlayer player) {
    return UnitSupportAttachment.get(unitType).stream()
        .filter(rule -> rule.getOffence() && rule.getAllied() && rule.getBonus() > 0)
        .filter(rule -> rule.getStrength() || rule.getRoll())
        .filter(rule -> rule.getNumber() > 0 && rule.getUnitType() != null)
        .filter(rule -> rule.getPlayers().contains(player))
        .toList();
  }

  /** Whether {@code defenders} hold {@code t} against the strongest attack and a combined one. */
  private boolean holds(final Territory t, final List<Unit> defenders) {
    final ProOtherMoveOptions enemyAttackOptions = territoryManager.getEnemyAttackOptions();
    final ProTerritory maxAttack = enemyAttackOptions.getMax(t);
    if (maxAttack == null) {
      return true;
    }
    final Set<Unit> attackers = new HashSet<>(maxAttack.getMaxUnits());
    attackers.addAll(maxAttack.getMaxAmphibUnits());
    final ProBattleResult result =
        calc.calculateBattleResults(
            proData, t, attackers, defenders, maxAttack.getMaxBombardUnits());
    return ProScoring.isHeld(result, t.equals(proData.getMyCapital()), proData.getWinPercentage())
        && !ProCaptureChainUtils.needsDefence(
            proData, t, chains.runAndLog(proData, calc, enemyAttackOptions, t, defenders));
  }

  /** Neither replaces nor buys {@code swappedInSupport}: the one just swapped in is enough. */
  private void upgradeUnitsWithRemainingPUs(
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final ProPurchaseOptionMap purchaseOptions,
      final List<ProPurchaseOption> airOptions,
      final List<UnitType> swappedInSupport) {

    if (resourceTracker.isEmpty()) {
      return;
    }
    ProLogger.info("Upgrade units with resources: " + resourceTracker);

    // Get all safe land place territories
    final List<ProPlaceTerritory> prioritizedLandTerritories = new ArrayList<>();
    for (final ProPurchaseTerritory ppt : purchaseTerritories.values()) {
      for (final ProPlaceTerritory placeTerritory : ppt.getCanPlaceTerritories()) {
        final Territory t = placeTerritory.getTerritory();
        if (!t.isWater()
            && placeTerritory.isCanHold()
            // Where the units die anyway, the cheapest will do
            && (!proData.isBeta()
                || t.equals(proData.getMyCapital())
                || holds(t, defendersIncludingBought(placeTerritory)))) {
          prioritizedLandTerritories.add(placeTerritory);
        }
      }
    }

    // Stock Hard upgrades for range, so it starts in far away territories; Beta upgrades for
    // firepower, so it starts at the front
    final Comparator<ProPlaceTerritory> byValue =
        Comparator.comparingDouble(ProPlaceTerritory::getStrategicValue);
    prioritizedLandTerritories.sort(proData.isBeta() ? byValue.reversed() : byValue);
    ProLogger.debug("Sorted land territories: " + prioritizedLandTerritories);

    // Loop through territories and upgrade units to long range attack units
    for (final ProPlaceTerritory placeTerritory : prioritizedLandTerritories) {
      final Territory t = placeTerritory.getTerritory();
      ProLogger.debug("Checking territory: " + t);

      // Determine units that can be produced in this territory
      final List<ProPurchaseOption> airAndLandPurchaseOptions = new ArrayList<>(airOptions);
      airAndLandPurchaseOptions.addAll(purchaseOptions.getLandOptions());
      airAndLandPurchaseOptions.removeIf(o -> swappedInSupport.contains(o.getUnitType()));
      final List<ProPurchaseOption> purchaseOptionsForTerritory =
          ProPurchaseValidationUtils.findPurchaseOptionsForTerritory(
              proData, player, airAndLandPurchaseOptions, t, isBid);

      // Purchase long range attack units for any remaining production; Beta may upgrade them all
      final int unitProduction = purchaseTerritories.get(t).getUnitProduction();
      int remainingUpgradeUnits = proData.isBeta() ? unitProduction : unitProduction / 3;
      while (true) {
        if (remainingUpgradeUnits <= 0) {
          break;
        }

        // Find cheapest placed purchase option
        ProPurchaseOption minPurchaseOption = null;
        for (final Unit u : findBoughtUnits(placeTerritory.getPlaceUnits())) {
          for (final ProPurchaseOption ppo : airAndLandPurchaseOptions) {
            if (u.getType().equals(ppo.getUnitType())
                && (minPurchaseOption == null || ppo.getCost() < minPurchaseOption.getCost())) {
              minPurchaseOption = ppo;
            }
          }
        }
        if (minPurchaseOption == null) {
          break;
        }

        // Remove options that cost too much PUs or production
        resourceTracker.removeTempPurchase(minPurchaseOption);
        removeInvalidPurchaseOptions(
            purchaseOptionsForTerritory, 1, List.of(), purchaseTerritories, 0, t);
        resourceTracker.clearTempPurchases();
        if (purchaseOptionsForTerritory.isEmpty()) {
          break;
        }

        // Determine best upgrade option: stock Hard prefers air units, Beta the most firepower per
        // extra PU without losing hit points
        // TODO: ensure map has carriers or air unit has range to reach enemy land mass
        ProPurchaseOption bestUpgradeOption = null;
        double maxEfficiency =
            proData.isBeta()
                ? 0
                : findUpgradeUnitEfficiency(minPurchaseOption, placeTerritory.getStrategicValue());
        for (final ProPurchaseOption ppo : purchaseOptionsForTerritory) {
          if (!ppo.isConsumesUnits()
              && ppo.getCost() > minPurchaseOption.getCost()
              && (ppo.isAir()
                  || placeTerritory.getStrategicValue() >= 0.25
                  // A unit that can't be shipped has a negative cost
                  || (ppo.getTransportCost() <= minPurchaseOption.getTransportCost()
                      && (ppo.getTransportCost() >= 0
                          || minPurchaseOption.getTransportCost() < 0)))) {
            double efficiency;
            if (proData.isBeta()) {
              efficiency = firepowerGainPerPu(ppo, minPurchaseOption);
            } else {
              efficiency = findUpgradeUnitEfficiency(ppo, placeTerritory.getStrategicValue());
              if (ppo.isAir()) {
                efficiency *= 10;
              }
            }
            if (ppo.getCarrierCost() > 0) {
              final int unusedLocalCarrierCapacity =
                  ProTransportUtils.getUnusedLocalCarrierCapacity(
                      player, t, placeTerritory.getPlaceUnits());
              final int neededFighters = unusedLocalCarrierCapacity / ppo.getCarrierCost();
              efficiency *= (1 + neededFighters);
            }
            if (efficiency > maxEfficiency) {
              bestUpgradeOption = ppo;
              maxEfficiency = efficiency;
            }
          }
        }
        if (bestUpgradeOption == null) {
          airAndLandPurchaseOptions.remove(minPurchaseOption);
          continue;
        }

        // Find units to remove
        final List<Unit> unitsToRemove = new ArrayList<>();
        int numUnitsToRemove = minPurchaseOption.getQuantity();
        for (final Unit u : findBoughtUnits(placeTerritory.getPlaceUnits())) {
          if (numUnitsToRemove <= 0) {
            break;
          }
          if (u.getType().equals(minPurchaseOption.getUnitType())) {
            unitsToRemove.add(u);
            numUnitsToRemove--;
          }
        }
        if (numUnitsToRemove > 0) {
          airAndLandPurchaseOptions.remove(minPurchaseOption);
          continue;
        }

        // Replace units
        resourceTracker.removePurchase(minPurchaseOption);
        remainingUpgradeUnits -= minPurchaseOption.getQuantity();
        placeTerritory.getPlaceUnits().removeAll(unitsToRemove);
        ProLogger.trace(t + ", removedUnits=" + unitsToRemove);
        for (int i = 0; i < unitsToRemove.size(); i++) {
          if (resourceTracker.hasEnough(bestUpgradeOption)) {
            resourceTracker.purchase(bestUpgradeOption);
            addUnitsToPlace(placeTerritory, bestUpgradeOption.createTempUnits());
          }
        }
      }
    }
  }

  /** The units to place that this purchase pays for, not those held from earlier turns. */
  private List<Unit> findBoughtUnits(final Collection<Unit> unitsToPlace) {
    final Collection<Unit> heldUnits = player.getUnits();
    return CollectionUtils.getMatches(unitsToPlace, u -> !heldUnits.contains(u));
  }

  /**
   * Determine efficiency value for upgrading to the given purchase option. If the strategic value
   * of the territory is low, then favor high movement units as its far from the enemy, otherwise
   * favor high defense.
   */
  private static double findUpgradeUnitEfficiency(
      final ProPurchaseOption ppo, final double strategicValue) {
    final double multiplier =
        (strategicValue >= 1) ? ppo.getDefenseEfficiency() : ppo.getMovement();
    return ppo.getAttackEfficiency() * multiplier * ppo.getCost() / ppo.getQuantity();
  }

  private IntegerMap<ProductionRule> populateProductionRuleMap(
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final ProPurchaseOptionMap purchaseOptions) {

    ProLogger.info("Populate production rule map");
    final List<Unit> boughtUnits = findBoughtUnits(placedUnits(purchaseTerritories));
    final IntegerMap<ProductionRule> purchaseMap = new IntegerMap<>();
    for (final ProPurchaseOption ppo : purchaseOptions.getAllOptions()) {
      final int numUnits =
          CollectionUtils.countMatches(boughtUnits, u -> u.getType().equals(ppo.getUnitType()));
      if (numUnits > 0) {
        final int numProductionRule = numUnits / ppo.getQuantity();
        purchaseMap.put(ppo.getProductionRule(), numProductionRule);
        ProLogger.info(numProductionRule + " " + ppo.getProductionRule());
      }
    }
    return purchaseMap;
  }

  private void placeDefenders(
      final Map<Territory, ProPurchaseTerritory> placeNonConstructionTerritories,
      final List<ProPlaceTerritory> needToDefendTerritories,
      final IAbstractPlaceDelegate placeDelegate) {
    ProLogger.info("Place defenders with units=" + player.getUnits());

    final ProOtherMoveOptions enemyAttackOptions = territoryManager.getEnemyAttackOptions();

    // Loop through prioritized territories and purchase defenders
    for (final ProPlaceTerritory placeTerritory : needToDefendTerritories) {
      final Territory t = placeTerritory.getTerritory();
      ProLogger.debug(
          "Placing defenders for "
              + t.getName()
              + ", enemyAttackers="
              + summarizeUnits(enemyAttackOptions.getMax(t).getMaxUnits())
              + ", amphibEnemyAttackers="
              + summarizeUnits(enemyAttackOptions.getMax(t).getMaxAmphibUnits())
              + ", defenders="
              + summarizeUnits(placeTerritory.getDefendingUnits()));

      // Check if any units can be placed
      final PlaceableUnits placeableUnits =
          placeDelegate.getPlaceableUnits(player.getMatches(Matches.unitIsNotConstruction()), t);
      if (placeableUnits.isError()) {
        ProLogger.trace(t + " can't place units with error: " + placeableUnits.getErrorMessage());
        continue;
      }

      // Find remaining unit production
      int remainingUnitProduction = placeableUnits.getMaxUnits();
      if (remainingUnitProduction == -1) {
        remainingUnitProduction = Integer.MAX_VALUE;
      }
      ProLogger.trace(t + ", remainingUnitProduction=" + remainingUnitProduction);

      // Place defenders and check battle results
      final List<Unit> unitsThatCanBePlaced = new ArrayList<>(placeableUnits.getUnits());
      final int landPlaceCount = Math.min(remainingUnitProduction, unitsThatCanBePlaced.size());
      final List<Unit> unitsToPlace = new ArrayList<>();
      ProBattleResult finalResult = new ProBattleResult();
      for (int i = 0; i < landPlaceCount; i++) {
        // Add defender
        unitsToPlace.add(unitsThatCanBePlaced.get(i));

        // Find current battle result
        final Set<Unit> enemyAttackingUnits =
            new HashSet<>(enemyAttackOptions.getMax(t).getMaxUnits());
        enemyAttackingUnits.addAll(enemyAttackOptions.getMax(t).getMaxAmphibUnits());
        final List<Unit> defenders = new ArrayList<>(placeTerritory.getDefendingUnits());
        defenders.addAll(unitsToPlace);
        finalResult =
            calc.calculateBattleResults(
                proData,
                t,
                enemyAttackingUnits,
                defenders,
                enemyAttackOptions.getMax(t).getMaxBombardUnits());

        // Break if it can be held
        if (ProScoring.isHeld(
            finalResult, t.equals(proData.getMyCapital()), proData.getWinPercentage())) {
          break;
        }
      }

      // Check to see if its worth trying to defend the territory
      if (!finalResult.isHasLandUnitRemaining()
          || finalResult.getTuvSwing() < placeTerritory.getMinBattleResult().getTuvSwing()
          || t.equals(proData.getMyCapital())) {
        ProLogger.trace(
            t + ", placedUnits=" + unitsToPlace + ", TUVSwing=" + finalResult.getTuvSwing());
        doPlace(t, unitsToPlace, placeDelegate);
      } else {
        setCantHoldPlaceTerritory(placeTerritory, placeNonConstructionTerritories);
        ProLogger.trace(
            t
                + ", unable to defend with placedUnits="
                + unitsToPlace
                + ", TUVSwing="
                + finalResult.getTuvSwing()
                + ", minTUVSwing="
                + placeTerritory.getMinBattleResult().getTuvSwing());
      }
    }
  }

  private void placeUnits(
      final List<ProPlaceTerritory> prioritizedTerritories,
      final IAbstractPlaceDelegate placeDelegate,
      final Predicate<Unit> unitMatch) {
    ProLogger.info("Place units=" + player.getUnits());

    // Loop through prioritized territories and place units
    for (final ProPlaceTerritory placeTerritory : prioritizedTerritories) {
      final Territory t = placeTerritory.getTerritory();
      ProLogger.debug("Checking place for " + t.getName());

      // Check if any units can be placed
      final PlaceableUnits placeableUnits =
          placeDelegate.getPlaceableUnits(player.getMatches(unitMatch), t);
      if (placeableUnits.isError()) {
        ProLogger.trace(t + " can't place units with error: " + placeableUnits.getErrorMessage());
        continue;
      }

      // Find remaining unit production
      int remainingUnitProduction = placeableUnits.getMaxUnits();
      if (remainingUnitProduction == -1) {
        remainingUnitProduction = Integer.MAX_VALUE;
      }
      ProLogger.trace(t + ", remainingUnitProduction=" + remainingUnitProduction);

      // Place as many units as possible
      final List<Unit> unitsThatCanBePlaced = new ArrayList<>(placeableUnits.getUnits());
      final int placeCount = Math.min(remainingUnitProduction, unitsThatCanBePlaced.size());
      final List<Unit> unitsToPlace = unitsThatCanBePlaced.subList(0, placeCount);
      ProLogger.trace(t + ", placedUnits=" + unitsToPlace);
      doPlace(t, unitsToPlace, placeDelegate);
    }
  }

  private void addUnitsToPlaceTerritory(
      final ProPlaceTerritory placeTerritory,
      final List<Unit> unitsToPlace,
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories) {
    // Add units to place territory
    for (final ProPurchaseTerritory purchaseTerritory : purchaseTerritories.values()) {
      for (final ProPlaceTerritory ppt : purchaseTerritory.getCanPlaceTerritories()) {

        // If place territory is equal to the current place territory and has remaining production
        if (placeTerritory.equals(ppt)
            && purchaseTerritory.getRemainingUnitProduction() > 0
            && ProPurchaseValidationUtils.canUnitsBePlaced(
                proData,
                unitsToPlace,
                player,
                ppt.getTerritory(),
                purchaseTerritory.getTerritory(),
                isBid)) {
          final List<Unit> constructions =
              CollectionUtils.getMatches(unitsToPlace, Matches.unitIsConstruction());
          unitsToPlace.removeAll(constructions);
          addUnitsToPlace(ppt, constructions);
          final int numUnits =
              Math.min(purchaseTerritory.getRemainingUnitProduction(), unitsToPlace.size());
          final List<Unit> units = unitsToPlace.subList(0, numUnits);
          addUnitsToPlace(ppt, units);
          units.clear();
        }
      }
    }
  }

  private void addUnitsToPlace(ProPlaceTerritory ppt, Collection<Unit> unitsToPlace) {
    if (unitsToPlace.isEmpty()) {
      return;
    }
    ppt.getPlaceUnits().addAll(unitsToPlace);
    ProLogger.trace(ppt.getTerritory() + ", placedUnits=" + unitsToPlace);
    // TODO: If consumed units can come from a different territory, this will need to change.
    Collection<Unit> candidateUnitsToConsume =
        CollectionUtils.difference(ppt.getTerritory().getUnits(), proData.getUnitsToBeConsumed());
    Collection<Unit> toConsume =
        ProPurchaseUtils.getUnitsToConsume(player, candidateUnitsToConsume, unitsToPlace);
    if (!toConsume.isEmpty()) {
      ProLogger.trace(" toConsume=" + toConsume);
      proData.getUnitsToBeConsumed().addAll(toConsume);
    }
  }

  private static void setCantHoldPlaceTerritory(
      final ProPlaceTerritory placeTerritory,
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories) {
    // Add units to place territory
    for (final ProPurchaseTerritory t : purchaseTerritories.values()) {
      for (final ProPlaceTerritory ppt : t.getCanPlaceTerritories()) {
        // If place territory is equal to the current place territory
        if (placeTerritory.equals(ppt)) {
          ppt.setCanHold(false);
        }
      }
    }
  }

  private void removeInvalidPurchaseOptions(
      final List<ProPurchaseOption> purchaseOptions,
      final int remainingUnitProduction,
      final List<Unit> unitsToPlace,
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final int remainingConstructions,
      final Territory territory) {
    ProPurchaseValidationUtils.removeInvalidPurchaseOptions(
        proData,
        player,
        startOfTurnData,
        purchaseOptions,
        resourceTracker,
        remainingUnitProduction,
        unitsToPlace,
        purchaseTerritories,
        remainingConstructions,
        territory);
  }

  private static List<ProPurchaseTerritory> getPurchaseTerritories(
      final ProPlaceTerritory placeTerritory,
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories) {
    final List<ProPurchaseTerritory> territories = new ArrayList<>();
    for (final ProPurchaseTerritory t : purchaseTerritories.values()) {
      if (t.getCanPlaceTerritories().contains(placeTerritory)) {
        territories.add(t);
      }
    }
    return territories;
  }

  private static void doPlace(
      final Territory t, final Collection<Unit> toPlace, final IAbstractPlaceDelegate del) {
    // Every placement at sea is refused until the decks there hold all waiting planes, which can
    // take several new carriers at once
    final List<Unit> oneByOne = new ArrayList<>(toPlace);
    final List<Unit> carriers = CollectionUtils.getMatches(toPlace, Matches.unitIsCarrier());
    if (!carriers.isEmpty()
        && del.placeUnits(carriers, t, IAbstractPlaceDelegate.BidMode.NOT_BID).isEmpty()) {
      oneByOne.removeAll(carriers);
    }
    for (final Unit unit : oneByOne) {
      del.placeUnits(List.of(unit), t, IAbstractPlaceDelegate.BidMode.NOT_BID)
          .ifPresent(
              message -> {
                ProLogger.warn(message);
                ProLogger.warn("Attempt was at: " + t + " with: " + unit);
              });
    }
    AbstractAi.movePause();
  }
}
