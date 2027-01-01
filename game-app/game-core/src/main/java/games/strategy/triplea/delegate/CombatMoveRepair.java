package games.strategy.triplea.delegate;

import games.strategy.engine.data.Change;
import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.Properties;
import games.strategy.triplea.formatter.MyFormatter;
import java.io.Serial;
import java.io.Serializable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.annotation.Nullable;
import lombok.Getter;
import org.triplea.java.collections.IntegerMap;

/**
 * The repairs bought so far in a combat move of the merged turn. They are paid and done at once,
 * and the player can change them until combat move ends. Units that give movement, such as air and
 * naval bases, are repaired in the purchase step before instead, as their bonus is worked out when
 * combat move starts.
 *
 * <p>A map that has the purchase after combat move keeps its repairs there.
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
    final Optional<String> refused = whyRefused(bridge.getData(), player, wanted);
    if (refused.isPresent()) {
      return Result.refused(refused.get());
    }
    return replace(bridge, player, made, wanted, movesMade);
  }

  /**
   * Takes back and pays back the repairs of units the player may no longer repair after a move was
   * undone, as when it was the capture of a factory. The change is recorded with the undo.
   */
  static @Nullable CombatMoveRepair afterUndo(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final CombatMoveRepair made,
      final List<UndoableMove> movesMade) {
    final GameData data = bridge.getData();
    final Set<GamePlayer> repairPlayers =
        CombatMovePurchase.getRepairPlayersForCurrentCombatMove(data, player);
    final Map<Unit, IntegerMap<RepairRule>> stillAllowed = new HashMap<>(made.rules);
    stillAllowed
        .keySet()
        .removeIf(unit -> !repairPlayers.contains(unit.getOwner()) || !isOnTheMap(data, unit));
    if (stillAllowed.size() == made.rules.size()) {
      return made;
    }
    final Result result = replace(bridge, player, made, stillAllowed, movesMade);
    return result.error() == null ? result.repair() : made;
  }

  private static Result replace(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final @Nullable CombatMoveRepair made,
      final Map<Unit, IntegerMap<RepairRule>> wanted,
      final List<UndoableMove> movesMade) {
    final GameData data = bridge.getData();
    final Change takeBack = made == null ? new CompositeChange() : made.change.invert();
    final IntegerMap<Resource> cost = PurchaseDelegate.getRepairCosts(wanted, player, data);
    final IntegerMap<Unit> repaired = new IntegerMap<>();
    final Change repairChange;
    // Tried on the host's own data first, and put back, so that nothing is sent unless it is
    // allowed.
    data.performChange(takeBack);
    try {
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
    } finally {
      data.performChange(takeBack.invert());
    }
    bridge
        .getHistoryWriter()
        .startEvent(
            player.getName()
                + (wanted.isEmpty()
                    ? " takes back the repairs of this combat move"
                    : " repairs damage of "
                        + MyFormatter.integerUnitMapToString(repaired, ", ", "x ", true)
                        + " during combat move"),
            changedUnits(made, wanted));
    bridge.addChange(new CompositeChange(takeBack, repairChange));
    return Result.made(
        wanted.isEmpty()
            ? null
            : new CombatMoveRepair(new CompositeChange(repairChange), wanted, repaired, cost));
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
      final Unit unit = entry.getKey();
      if (!CombatMovePurchase.repairableDuringCombatMove().test(unit)) {
        return Optional.of(
            I18n.text("rules.CombatMoveRepair.baseBeforeMoving", unit.getType().getName()));
      }
      if (!repairPlayers.contains(unit.getOwner())
          || !allowedRules.containsAll(entry.getValue().keySet())) {
        return Optional.of(
            I18n.text("rules.CombatMoveRepair.mayNotRepair", unit.getType().getName()));
      }
    }
    return Optional.empty();
  }

  private static boolean isOnTheMap(final GameData data, final Unit unit) {
    return data.getMap().getTerritories().stream()
        .anyMatch(territory -> territory.getUnitCollection().contains(unit));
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
