package games.strategy.triplea.planner;

import games.strategy.engine.data.NamedAttachable;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.ResourceCollection;
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.delegate.Matches;
import java.util.List;
import java.util.function.ToIntFunction;
import org.triplea.java.collections.IntegerMap;

/**
 * What a player can buy of the purchase they planned.
 *
 * @param rules How often to use each production rule.
 * @param leftOut The units and resources that the player can't afford or may not buy.
 */
public record PlannedPurchase(
    IntegerMap<ProductionRule> rules, IntegerMap<NamedAttachable> leftOut) {

  /**
   * Leaves out what the player can't afford or may not buy. The rules that come first in the
   * frontier go first.
   *
   * @param frontier The rules the player can use now.
   * @param ownedCount How many units of a type the player has already.
   */
  static PlannedPurchase limit(
      final IntegerMap<ProductionRule> planned,
      final List<ProductionRule> frontier,
      final ResourceCollection budget,
      final ToIntFunction<UnitType> ownedCount) {
    final IntegerMap<ProductionRule> wanted = useRulesOf(frontier, planned);
    final IntegerMap<ProductionRule> rules = new IntegerMap<>();
    final IntegerMap<NamedAttachable> bought = new IntegerMap<>();
    ResourceCollection left = budget;
    for (final ProductionRule rule : frontier) {
      final int affordable = Math.min(wanted.getInt(rule), left.fitsHowOften(rule.getCosts()));
      final int count = Math.min(affordable, getBuildLimit(rule, bought, ownedCount));
      if (count > 0) {
        rules.put(rule, count);
        bought.addMultiple(rule.getResults(), count);
        final IntegerMap<Resource> costs = new IntegerMap<>();
        costs.addMultiple(rule.getCosts(), count);
        left = left.difference(new ResourceCollection(budget.getData(), costs));
      }
    }
    final IntegerMap<NamedAttachable> leftOut = new IntegerMap<>();
    for (final ProductionRule rule : wanted.keySet()) {
      final int missing = wanted.getInt(rule) - rules.getInt(rule);
      if (missing > 0) {
        leftOut.addMultiple(rule.getResults(), missing);
      }
    }
    return new PlannedPurchase(rules, leftOut);
  }

  /** A technology can replace a rule by one that makes the same units at another cost. */
  private static IntegerMap<ProductionRule> useRulesOf(
      final List<ProductionRule> frontier, final IntegerMap<ProductionRule> planned) {
    final IntegerMap<ProductionRule> replaced = new IntegerMap<>();
    for (final ProductionRule rule : planned.keySet()) {
      final ProductionRule usable =
          frontier.contains(rule)
              ? rule
              : frontier.stream()
                  .filter(other -> other.getResults().equals(rule.getResults()))
                  .findFirst()
                  .orElse(rule);
      replaced.add(usable, planned.getInt(rule));
    }
    return replaced;
  }

  /** Returns how often the rule can be used before the player has too many units of a type. */
  private static int getBuildLimit(
      final ProductionRule rule,
      final IntegerMap<NamedAttachable> bought,
      final ToIntFunction<UnitType> ownedCount) {
    return rule.getResults().keySet().stream()
        .filter(UnitType.class::isInstance)
        .map(UnitType.class::cast)
        .filter(Matches.unitTypeHasMaxBuildRestrictions())
        .mapToInt(
            type -> {
              final int room =
                  type.getUnitAttachment().getMaxBuiltPerPlayer()
                      - ownedCount.applyAsInt(type)
                      - bought.getInt(type);
              return Math.max(0, room) / rule.getResults().getInt(type);
            })
        .min()
        .orElse(Integer.MAX_VALUE);
  }
}
