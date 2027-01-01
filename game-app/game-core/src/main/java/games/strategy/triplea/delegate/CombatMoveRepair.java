package games.strategy.triplea.delegate;

import games.strategy.engine.data.Change;
import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.Properties;
import games.strategy.triplea.formatter.MyFormatter;
import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import lombok.Getter;
import org.triplea.java.collections.IntegerMap;

/**
 * The repairs bought so far in a combat move of the merged turn. They are paid and done at once, so
 * that a repaired air or naval base gives its movement bonus during the same move, also to units
 * that have already moved. The player can change them until combat move ends, unless a unit would
 * then have moved further than it may.
 *
 * <p>A map that has the purchase after combat move keeps its repairs there, as a base repaired
 * earlier would help units in moves it never could.
 */
public class CombatMoveRepair implements Serializable {
  @Serial private static final long serialVersionUID = 4437210986230927634L;

  private final CompositeChange change;
  @Getter private final Map<Unit, IntegerMap<RepairRule>> rules;
  @Getter private final IntegerMap<Unit> repaired;
  @Getter private final IntegerMap<Resource> cost;

  private CombatMoveRepair(
      final CompositeChange change,
      final Map<Unit, IntegerMap<RepairRule>> rules,
      final IntegerMap<Unit> repaired,
      final IntegerMap<Resource> cost) {
    this.change = change;
    this.rules = rules;
    this.repaired = repaired;
    this.cost = cost;
  }

  /**
   * Replaces the repairs made so far in this combat move, {@code made}, with {@code repairRules}.
   * Returns the repairs now in place, none if all were taken back, or why the change was refused.
   */
  static Result change(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final @Nullable CombatMoveRepair made,
      final Map<Unit, IntegerMap<RepairRule>> repairRules,
      final List<UndoableMove> movesMade) {
    final Map<Unit, IntegerMap<RepairRule>> wanted = withoutZeros(repairRules);
    if (wanted.equals(made == null ? Map.of() : made.rules)) {
      return Result.made(made);
    }
    return replace(
        bridge,
        player,
        made,
        wanted,
        movesMade,
        repaired ->
            bridge
                .getHistoryWriter()
                .startEvent(
                    player.getName()
                        + (wanted.isEmpty()
                            ? " takes back the repairs of this move"
                            : " repairs damage of "
                                + MyFormatter.integerUnitMapToString(repaired, ", ", "x ", true)
                                + (bridge.getData().getSequence().getStep().isNonCombat()
                                    ? " during non combat move"
                                    : " during combat move")),
                    changedUnits(made, wanted)));
  }

  /**
   * Makes {@code made} again after a move was undone, so that a unit that may move again gets the
   * bonus it was left out of. The change is recorded with the undo.
   */
  static CombatMoveRepair redo(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final CombatMoveRepair made,
      final List<UndoableMove> movesMade) {
    final Result result = replace(bridge, player, made, made.rules, movesMade, repaired -> {});
    return result.error() == null ? result.repair() : made;
  }

  private static Result replace(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final @Nullable CombatMoveRepair made,
      final Map<Unit, IntegerMap<RepairRule>> wanted,
      final List<UndoableMove> movesMade,
      final Consumer<IntegerMap<Unit>> writeHistory) {
    final GameData data = bridge.getData();
    final Optional<String> refused = whyRefused(data, player, wanted);
    if (refused.isPresent()) {
      return Result.refused(refused.get());
    }
    final Map<Unit, Integer> maxBefore = maxMovement(data, player);
    final Change takeBack = made == null ? new CompositeChange() : made.change.invert();
    final IntegerMap<Resource> cost = PurchaseDelegate.getRepairCosts(wanted, player, data);
    final IntegerMap<Unit> repaired = new IntegerMap<>();
    final Change repairChange;
    final Change bonusChange;
    // Tried on the host's own data first, and put back, so that nothing is sent unless it is
    // allowed; working out which unit a repair helped would get confusing.
    final List<Change> tried = new ArrayList<>();
    try {
      apply(data, takeBack, tried);
      final IntegerMap<Resource> spendable =
          CombatMovePlan.spendable(player, CombatMovePlan.gainedDuring(player, movesMade));
      if (!spendable.greaterThanOrEqualTo(cost)) {
        return Result.refused(I18n.text("rules.PurchaseDelegate.notEnoughResources"));
      }
      final int carriers =
          CombatMovePlan.affordableCarriers(
              player, CombatMovePlan.plannedCarriersNeeded(movesMade), spendable);
      final IntegerMap<Resource> withCarriers = new IntegerMap<>(cost);
      withCarriers.add(CombatMovePlan.costOfCarriers(player, carriers));
      if (!spendable.greaterThanOrEqualTo(withCarriers)) {
        return Result.refused(I18n.text("rules.CombatMovePlan.carriersToBuy", carriers));
      }
      final IntegerMap<Unit> newDamage =
          PurchaseDelegate.getDamageAfterRepairs(PurchaseDelegate.getUnitRepairs(wanted));
      if (newDamage.size() != wanted.size()) {
        return Result.refused(I18n.text("rules.CombatMoveRepair.nothingToRepair"));
      }
      newDamage
          .keySet()
          .forEach(unit -> repaired.put(unit, unit.getUnitDamage() - newDamage.getInt(unit)));
      repairChange = repairChange(data, player, newDamage, cost);
      apply(data, repairChange, tried);
      bonusChange = bonusChange(data, player, newDamage.keySet(), movesMade, maxBefore);
      apply(data, bonusChange, tried);
      final Optional<Unit> movedTooFar = movedTooFar(data, player, maxBefore);
      if (movedTooFar.isPresent()) {
        return Result.refused(
            I18n.text("rules.CombatMoveRepair.bonusUsed", movedTooFar.get().getType().getName()));
      }
    } finally {
      Collections.reverse(tried);
      tried.forEach(change -> data.performChange(change.invert()));
    }
    writeHistory.accept(repaired);
    final CompositeChange all = new CompositeChange(takeBack, repairChange, bonusChange);
    bridge.addChange(all);
    return Result.made(
        wanted.isEmpty()
            ? null
            : new CombatMoveRepair(
                new CompositeChange(repairChange, bonusChange), wanted, repaired, cost));
  }

  private static Map<Unit, IntegerMap<RepairRule>> withoutZeros(
      final Map<Unit, IntegerMap<RepairRule>> repairRules) {
    final Map<Unit, IntegerMap<RepairRule>> wanted = new HashMap<>();
    repairRules.forEach(
        (unit, rules) -> {
          final IntegerMap<RepairRule> nonZero = new IntegerMap<>();
          rules.entrySet().stream()
              .filter(entry -> entry.getValue() != 0)
              .forEach(entry -> nonZero.put(entry.getKey(), entry.getValue()));
          if (!nonZero.isEmpty()) {
            wanted.put(unit, nonZero);
          }
        });
    return wanted;
  }

  private static Optional<String> whyRefused(
      final GameData data,
      final GamePlayer player,
      final Map<Unit, IntegerMap<RepairRule>> repairRules) {
    if (CombatMovePurchase.findPurchaseDelegateForCurrentCombatMove(data, player)
            .filter(delegate -> delegate.isPurchaseLeftForCombatMove(player))
            .isEmpty()
        || CombatMovePurchase.isBuyingAfterCombatMoveAnyway(data, player)) {
      return Optional.of(I18n.text("rules.CombatMoveRepair.notInMergedTurn"));
    }
    if (!Properties.getDamageFromBombingDoneToUnitsInsteadOfTerritories(data.getProperties())
        || player.getRepairFrontier() == null) {
      return Optional.of(I18n.text("rules.CombatMoveRepair.noRepairsInGame"));
    }
    if (repairRules.values().stream().anyMatch(rules -> !rules.isPositive())) {
      return Optional.of(I18n.text("rules.PurchaseDelegate.negativeQuantity"));
    }
    final Set<GamePlayer> repairPlayers =
        CombatMovePurchase.getRepairPlayersForCurrentCombatMove(data, player);
    final List<RepairRule> allowedRules = player.getRepairFrontier().getRules();
    for (final Map.Entry<Unit, IntegerMap<RepairRule>> entry : repairRules.entrySet()) {
      if (!repairPlayers.contains(entry.getKey().getOwner())
          || !allowedRules.containsAll(entry.getValue().keySet())) {
        return Optional.of(
            I18n.text("rules.CombatMoveRepair.mayNotRepair", entry.getKey().getType().getName()));
      }
    }
    return Optional.empty();
  }

  private static void apply(final GameData data, final Change change, final List<Change> tried) {
    data.performChange(change);
    tried.add(change);
  }

  private static Change repairChange(
      final GameData data,
      final GamePlayer player,
      final IntegerMap<Unit> newDamage,
      final IntegerMap<Resource> cost) {
    final CompositeChange change = new CompositeChange();
    if (!newDamage.isEmpty()) {
      change.add(PurchaseDelegate.damageChange(data, newDamage));
    }
    for (final Map.Entry<Resource, Integer> entry : cost.entrySet()) {
      change.add(ChangeFactory.changeResourcesChange(player, entry.getKey(), -entry.getValue()));
    }
    return change;
  }

  /**
   * Raises the bonus of units that started the turn where a repaired unit now gives more, the way
   * the bonus is worked out when combat move starts. A unit already out of movement before the
   * change gets nothing, so that it stays out.
   */
  private static Change bonusChange(
      final GameData data,
      final GamePlayer player,
      final Collection<Unit> repairedUnits,
      final List<UndoableMove> movesMade,
      final Map<Unit, Integer> maxBefore) {
    final CompositeChange change = new CompositeChange();
    if (repairedUnits.isEmpty()
        || !Properties.getUnitsMayGiveBonusMovement(data.getProperties())
        || !GameStepPropertiesHelper.isGiveBonusMovement(data)) {
      return change;
    }
    final Set<Territory> near = new HashSet<>();
    for (final Territory territory : data.getMap().getTerritories()) {
      if (!Collections.disjoint(territory.getUnits(), repairedUnits)) {
        near.add(territory);
        near.addAll(data.getMap().getNeighbors(territory));
      }
    }
    for (final Territory territory : data.getMap().getTerritories()) {
      for (final Unit unit : territory.getUnits()) {
        if (!unit.isOwnedBy(player) || isOutOfMovement(unit, maxBefore.get(unit))) {
          continue;
        }
        final Territory start = startOfTurn(unit, territory, movesMade);
        if (!near.contains(start)) {
          continue;
        }
        final int bonus = MoveDelegate.bonusMovementAt(player, data, start, unit).orElse(0);
        if (bonus > unit.getBonusMovement()) {
          change.add(
              ChangeFactory.unitPropertyChange(unit, bonus, Unit.PropertyName.BONUS_MOVEMENT));
        }
      }
    }
    return change;
  }

  private static Territory startOfTurn(
      final Unit unit, final Territory now, final List<UndoableMove> movesMade) {
    return movesMade.stream()
        .filter(move -> move.getUnits().contains(unit))
        .findFirst()
        .map(UndoableMove::getRoute)
        .map(Route::getStart)
        .orElse(now);
  }

  private static Map<Unit, Integer> maxMovement(final GameData data, final GamePlayer player) {
    final Map<Unit, Integer> max = new HashMap<>();
    for (final Territory territory : data.getMap().getTerritories()) {
      for (final Unit unit : territory.getUnits()) {
        if (unit.isOwnedBy(player)) {
          max.put(unit, unit.getMaxMovementAllowed());
        }
      }
    }
    return max;
  }

  /**
   * A unit moved too far if it is now beyond its movement but wasn't before the change. One marked
   * as out of movement, such as after unloading, was already beyond it.
   */
  private static Optional<Unit> movedTooFar(
      final GameData data, final GamePlayer player, final Map<Unit, Integer> maxBefore) {
    return maxMovement(data, player).entrySet().stream()
        .filter(entry -> isOutOfMovement(entry.getKey(), entry.getValue()))
        .map(Map.Entry::getKey)
        .filter(unit -> !isOutOfMovement(unit, maxBefore.get(unit)))
        .findAny();
  }

  private static boolean isOutOfMovement(final Unit unit, final @Nullable Integer max) {
    return max != null && unit.getAlreadyMoved().compareTo(BigDecimal.valueOf(max)) > 0;
  }

  private static Set<Unit> changedUnits(
      final @Nullable CombatMoveRepair made, final Map<Unit, IntegerMap<RepairRule>> wanted) {
    final Set<Unit> units = new HashSet<>(wanted.keySet());
    if (made != null) {
      units.addAll(made.rules.keySet());
    }
    return units;
  }

  /** Either the repairs in place, null for none, or why a change was refused. */
  record Result(@Nullable CombatMoveRepair repair, @Nullable String error) {
    static Result made(final @Nullable CombatMoveRepair repair) {
      return new Result(repair, null);
    }

    static Result refused(final String error) {
      return new Result(null, error);
    }
  }
}
