package games.strategy.triplea.delegate;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.NamedAttachable;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.Properties;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.function.IntPredicate;
import javax.annotation.Nullable;
import lombok.experimental.UtilityClass;
import org.triplea.java.collections.IntegerMap;

/**
 * Rules for the units planned and the money spent while buying during combat move, or non-combat
 * move, which the host enforces.
 *
 * <p>Resources gained during combat move, as by taking an empty enemy capital, can't be spent until
 * it ends, as if the move happened all at once when it is done. A map's own purchase step after
 * combat move can spend them, an added one can't.
 *
 * <p>Planned carriers count for landing like carriers bought in the normal purchase step, and a
 * carrier can't be taken off the plan while a plane's move needs it. They don't count on a map that
 * has the purchase after combat move, where planes could never rely on them.
 */
@UtilityClass
public class CombatMovePlan {
  private static final ThreadLocal<Integer> plannedCarrierLimit = new ThreadLocal<>();

  public static IntegerMap<Resource> gainedDuring(
      final GamePlayer player, final Collection<? extends AbstractUndoableMove> moves) {
    final IntegerMap<Resource> gained = new IntegerMap<>();
    moves.forEach(move -> gained.add(move.getResourcesGainedBy(player)));
    return gained;
  }

  public static IntegerMap<Resource> spendable(
      final GamePlayer player, final IntegerMap<Resource> gained) {
    return CombatMovePurchase.leftAfter(player.getResources().getResourcesCopy(), gained);
  }

  /** Called by the host when a player changes what they plan to buy during combat move. */
  public static @Nullable String setPlan(
      final GameData data,
      final GamePlayer player,
      final IntegerMap<ProductionRule> plan,
      final List<UndoableMove> moves) {
    if (!plan.isPositive()) {
      return I18n.text("rules.PurchaseDelegate.negativeQuantity");
    }
    final PurchaseDelegate delegate =
        CombatMovePurchase.findPurchaseDelegateForCurrentCombatMove(data, player)
            .filter(d -> d.isPurchaseLeftForCombatMove(player))
            .orElse(null);
    if (delegate == null) {
      return I18n.text("rules.CombatMovePlan.notInMergedTurn");
    }
    final IntegerMap<Resource> spendable = spendable(player, gainedDuring(player, moves));
    if (!spendable.greaterThanOrEqualTo(CombatMovePurchase.costOf(plan))) {
      return I18n.text("rules.PurchaseDelegate.notEnoughResources");
    }
    if (carriersIn(plan, player).size()
        < affordableCarriers(player, plannedCarriersNeeded(moves), spendable)) {
      return I18n.text("rules.CombatMovePlan.carrierNeeded");
    }
    delegate.setPendingProductionRules(new IntegerMap<>(plan));
    return null;
  }

  /**
   * Returns the carriers planned during this combat move as units that are not on the map, so that
   * planes can count on them like on carriers bought in the normal purchase step.
   */
  public static List<Unit> plannedCarriers(final GameData data, final GamePlayer player) {
    if (!(Properties.getLhtrCarrierProductionRules(data.getProperties())
            || Properties.getLandExistingFightersOnNewCarriers(data.getProperties()))
        || CombatMovePurchase.isBuyingAfterCombatMoveAnyway(data, player)) {
      return List.of();
    }
    final List<Unit> carriers =
        CombatMovePurchase.findPurchaseDelegateForCurrentCombatMove(data, player)
            .filter(d -> d.isPurchaseLeftForCombatMove(player))
            .map(PurchaseDelegate::getPendingProductionRules)
            .map(plan -> carriersIn(plan, player))
            .orElseGet(List::of);
    final Integer limit = plannedCarrierLimit.get();
    return limit == null || limit >= carriers.size() ? carriers : carriers.subList(0, limit);
  }

  /**
   * Returns how many of the planned carriers a move needs: the fewest for which {@code isValidWith}
   * still accepts it.
   */
  public static int plannedCarriersNeeded(
      final GameData data, final GamePlayer player, final IntPredicate isValidWith) {
    final int planned = plannedCarriers(data, player).size();
    for (int limit = 0; limit < planned; limit++) {
      plannedCarrierLimit.set(limit);
      try {
        if (isValidWith.test(limit)) {
          return limit;
        }
      } finally {
        plannedCarrierLimit.remove();
      }
    }
    return planned;
  }

  public static int plannedCarriersNeeded(final Collection<UndoableMove> moves) {
    return moves.stream().mapToInt(UndoableMove::getPlannedCarriersNeeded).max().orElse(0);
  }

  /**
   * Returns how many of the {@code needed} carriers {@code spendable} can buy. Money spent by moves
   * made after the lock, such as on fuel, can leave too little, and the turn must still end.
   */
  public static int affordableCarriers(
      final GamePlayer player, final int needed, final IntegerMap<Resource> spendable) {
    int count = needed;
    while (count > 0 && !spendable.greaterThanOrEqualTo(costOfCarriers(player, count))) {
      count--;
    }
    return count;
  }

  /** The cost of buying {@code count} carriers the cheapest way the player can. */
  public static IntegerMap<Resource> costOfCarriers(final GamePlayer player, final int count) {
    if (count <= 0 || player.getProductionFrontier() == null) {
      return new IntegerMap<>();
    }
    return player.getProductionFrontier().getRules().stream()
        .filter(rule -> !carriersIn(single(rule), player).isEmpty())
        .min(
            Comparator.comparingDouble(
                rule ->
                    (double) rule.getCosts().totalValues()
                        / carriersIn(single(rule), player).size()))
        .map(
            rule -> {
              final int perRule = carriersIn(single(rule), player).size();
              final IntegerMap<Resource> cost = new IntegerMap<>(rule.getCosts());
              cost.multiplyAllValuesBy((count + perRule - 1) / perRule);
              return cost;
            })
        .orElseGet(IntegerMap::new);
  }

  private static IntegerMap<ProductionRule> single(final ProductionRule rule) {
    final IntegerMap<ProductionRule> one = new IntegerMap<>();
    one.put(rule, 1);
    return one;
  }

  static List<Unit> carriersIn(final IntegerMap<ProductionRule> plan, final GamePlayer player) {
    final List<Unit> carriers = new ArrayList<>();
    for (final ProductionRule rule : plan.keySet()) {
      for (final NamedAttachable result : rule.getResults().keySet()) {
        if (result instanceof UnitType type
            && type.getUnitAttachment().getCarrierCapacity() != -1) {
          carriers.addAll(
              type.createTemp(plan.getInt(rule) * rule.getResults().getInt(result), player));
        }
      }
    }
    return carriers;
  }
}
