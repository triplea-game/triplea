package games.strategy.triplea.ai.pro.util;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameSequence;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.RelationshipTracker;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.Properties;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.OriginalOwnerTracker;
import games.strategy.triplea.delegate.TerritoryEffectHelper;
import games.strategy.triplea.delegate.battle.BattleState;
import games.strategy.triplea.delegate.battle.BattleTracker;
import games.strategy.triplea.delegate.battle.casualty.CasualtySelector;
import games.strategy.triplea.delegate.power.calculator.CombatValueBuilder;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;
import lombok.experimental.UtilityClass;
import org.triplea.java.collections.CollectionUtils;

/** Casualty choices for ProAI that look past unit cost. */
@UtilityClass
public class ProCasualtyUtils {

  /**
   * Rough chance that a captured territory is still the captor's after the enemy's next turn, by
   * the combat plan's can-hold verdict.
   */
  static final double HOLD_CHANCE_CAN_HOLD = 0.75;

  static final double HOLD_CHANCE_TRADE = 0.2;
  static final double VICTORY_CITY_VALUE = 5;

  /** A unit that costs more than this many times another one outlives it. */
  private static final double DEAR_COST_RATIO = 1.5;

  /**
   * The order in which the Pro AI's own casualty choice loses {@code attackers} in a sea battle at
   * {@code site}, as the battle calculator reads it.
   */
  static String findSeaAttackOrderOfLosses(
      final ProData proData,
      final Territory site,
      final Collection<Unit> attackers,
      final Collection<Unit> defenders) {
    final GameData data = proData.getData();
    final List<Unit> order =
        new ArrayList<>(
            CasualtySelector.getCasualtyOrderOfLoss(
                CollectionUtils.getMatches(
                    attackers, Matches.unitCanBeInBattle(true, false, 1, true)),
                proData.getPlayer(),
                CombatValueBuilder.mainCombatValue()
                    .enemyUnits(defenders)
                    .friendlyUnits(attackers)
                    .side(BattleState.Side.OFFENSE)
                    .gameSequence(data.getSequence())
                    .supportAttachments(data.getUnitTypeList().getSupportRules())
                    .lhtrHeavyBombers(Properties.getLhtrHeavyBombers(data.getProperties()))
                    .gameDiceSides(data.getDiceSides())
                    .territoryEffects(TerritoryEffectHelper.getEffects(site))
                    .build(),
                site,
                proData.getUnitValueMap(),
                data));
    moveDearUnitsBack(order, proData);
    return ProTransportUtils.interleaveUnitsCarriersAndPlanes(order, 0).stream()
        .map(unit -> "1^" + unit.getType().getName())
        .collect(Collectors.joining(";"));
  }

  /** Reorders {@code casualtyOrder} so that units outlive those that cost far less. */
  public static void moveDearUnitsBack(final List<Unit> casualtyOrder, final ProData proData) {
    boolean needToCheck = true;
    while (needToCheck) {
      needToCheck = false;
      for (int i = 0; i < casualtyOrder.size() - 1; i++) {
        final Unit unit1 = casualtyOrder.get(i);
        final Unit unit2 = casualtyOrder.get(i + 1);
        if (ProPurchaseUtils.getCost(proData, unit1)
            > DEAR_COST_RATIO * ProPurchaseUtils.getCost(proData, unit2)) {
          casualtyOrder.set(i, unit2);
          casualtyOrder.set(i + 1, unit1);
          needToCheck = true;
        }
      }
    }
  }

  /** What taking {@code site} is worth in PUs to {@code captor}, read from the game state. */
  public static double captureValue(
      final Territory site, final GamePlayer captor, final boolean canHold, final GameData data) {
    final Optional<TerritoryAttachment> ta = TerritoryAttachment.get(site);
    if (ta.isEmpty()) {
      return 0;
    }
    final GamePlayer owner = site.getOwner();
    final RelationshipTracker relationships = data.getRelationshipTracker();
    final List<GamePlayer> nextPlayers = ProUtils.getOtherPlayersInTurnOrder(captor);
    boolean ownerAllyMovesFirst = false;
    for (final GamePlayer p : nextPlayers) {
      if (p.equals(owner)) {
        break;
      }
      ownerAllyMovesFirst |= relationships.isAllied(p, owner);
    }
    // An ally's capital keeps its full income: freeing it is worth more than that, uncounted here.
    final boolean allyCollectsAfterEnemyMoves =
        ProUtils.liberatedCapitalOwner(site, captor, data).isEmpty()
            && OriginalOwnerTracker.getOriginalOwner(site)
                .filter(o -> !o.equals(owner) && relationships.isAllied(o, captor))
                .map(o -> BattleTracker.getNewOwnerForTakeOver(site, captor, o, data))
                .filter(newOwner -> !newOwner.equals(captor))
                // As in 'BattleTracker#takeOverBeforeSound': only for what the captor would keep.
                .or(
                    () ->
                        ta.get().getCaptureOwnershipChanges().stream()
                            .filter(change -> change.capturingPlayer.equals(captor))
                            .map(change -> change.receivingPlayer)
                            .filter(receiver -> !receiver.equals(captor))
                            .findFirst())
                .filter(newOwner -> enemyMovesBeforeEndTurnOf(newOwner, captor, data))
                .isPresent();
    final int production = ta.get().getProduction();
    return captureValue(
        production * Properties.getPuMultiplier(data.getProperties()),
        ProMatches.territoryHasInfraFactoryAndIsLand().test(site) ? production : 0,
        ta.get().getVictoryCity() > 0,
        ProUtils.capturedTreasury(site, data),
        ProUtils.captureStopsIncome(site, data.getMap()),
        ProUtils.getPlayerProduction(owner, data),
        canHold,
        ownerAllyMovesFirst,
        allyCollectsAfterEnemyMoves);
  }

  /**
   * Whether a player at war with {@code captor} has a combat move before {@code collector} next
   * collects. Read from the steps: a player with no combat move of its own still ends its turn.
   */
  private static boolean enemyMovesBeforeEndTurnOf(
      final GamePlayer collector, final GamePlayer captor, final GameData data) {
    final GameSequence sequence = data.getSequence();
    final RelationshipTracker relationships = data.getRelationshipTracker();
    for (int i = 0; i < sequence.size(); i++) {
      final GameStep step = sequence.getStep((sequence.getStepIndex() + i) % sequence.size());
      final GamePlayer stepPlayer = step.getPlayerId();
      if (collector.equals(stepPlayer) && GameStep.isEndTurnStepName(step.getName())) {
        return false;
      }
      if (stepPlayer != null
          && GameStep.isCombatMoveStepName(step.getName())
          && relationships.isAtWar(stepPlayer, captor)) {
        return true;
      }
    }
    return false;
  }

  /**
   * What capturing a land territory is worth in PUs to the captor. Certain even if it's retaken:
   * any treasury taken and its income (collected once), unless it goes to an ally that collects
   * only after an enemy has moved, so then weighted by the chance of holding it. A factory denies
   * the owner its next placement there, worth up to its capacity, unless an ally of the owner
   * moving first can retake it, so then weighted by the chance of holding it. Weighted by that
   * chance too: a turn of the territory's income denied to the owner, a victory city, and the
   * owner's whole income if losing this capital stops it collecting.
   *
   * @param factoryCapacity the units the owner could place here, 0 without a factory
   * @param ownerIncome the owner's total income, this territory's included, which caps what it buys
   *     at the factory
   * @param ownerAllyMovesFirst whether an ally of the owner moves before the owner's next turn
   * @param allyCollectsAfterEnemyMoves whether the territory goes to an ally of the captor, as its
   *     original owner or by {@code whenCapturedByGoesTo}, and an enemy moves before that ally's
   *     next turn
   */
  static double captureValue(
      final double income,
      final int factoryCapacity,
      final boolean victoryCity,
      final double treasuryTaken,
      final boolean deniesOwnerIncome,
      final double ownerIncome,
      final boolean canHold,
      final boolean ownerAllyMovesFirst,
      final boolean allyCollectsAfterEnemyMoves) {
    final double hold = canHold ? HOLD_CHANCE_CAN_HOLD : HOLD_CHANCE_TRADE;
    final double placementDenied =
        Math.min(factoryCapacity, ownerIncome) * (ownerAllyMovesFirst ? hold : 1);
    final double held =
        (deniesOwnerIncome ? ownerIncome : income) + (victoryCity ? VICTORY_CITY_VALUE : 0);
    return income * (allyCollectsAfterEnemyMoves ? hold : 1)
        + treasuryTaken
        + placementDenied
        + hold * held;
  }

  /** Keep {@code landToKeep} alive by losing {@code airToLose} instead. */
  public record KeepLandSwap(Unit landToKeep, Unit airToLose) {
    public List<Unit> apply(final Collection<Unit> killed) {
      final List<Unit> swapped = new ArrayList<>(killed);
      swapped.remove(landToKeep);
      swapped.add(airToLose);
      return swapped;
    }
  }

  /**
   * For an attacker on land: if {@code killed} takes every land unit still alive while air
   * survives, the swap that keeps the most valuable of those land units by losing the cheapest
   * surviving air unit that these hits may take. Only land units capture, so without it a won
   * battle leaves the territory to the defender.
   *
   * @param attackersAlive the attacker's units in the battle not yet marked as casualties,
   *     including {@code killed}
   * @param selectFrom the units these hits may take
   * @param damaged units these hits damage instead of kill; never also killed
   */
  public static Optional<KeepLandSwap> findKeepLandSwap(
      final Collection<Unit> killed,
      final Collection<Unit> attackersAlive,
      final Collection<Unit> selectFrom,
      final Collection<Unit> damaged,
      final ToDoubleFunction<Unit> value) {
    final List<Unit> survivors = new ArrayList<>(attackersAlive);
    survivors.removeAll(killed);
    if (survivors.stream().anyMatch(Matches.unitIsLand())) {
      return Optional.empty();
    }
    final Optional<Unit> landToKeep =
        killed.stream()
            .filter(Matches.unitIsLand())
            .filter(attackersAlive::contains)
            .max(Comparator.comparingDouble(value));
    final Optional<Unit> airToLose =
        survivors.stream()
            .filter(Matches.unitIsAir())
            .filter(selectFrom::contains)
            .filter(u -> !damaged.contains(u))
            .min(Comparator.comparingDouble(value));
    if (landToKeep.isEmpty() || airToLose.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(new KeepLandSwap(landToKeep.get(), airToLose.get()));
  }
}
