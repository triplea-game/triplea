package games.strategy.triplea.delegate;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.attachments.TerritoryAttachment;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.triplea.java.collections.IntegerMap;

/**
 * What a player looks at when deciding what to buy. If it is the same when a move is done and when
 * the units planned during it are bought, nothing in between, such as a trigger, was news to the
 * player.
 *
 * <p>Left out is what some maps switch back and forth every turn at that point, or the player would
 * be asked again every turn: unit stats, and who owns a territory without the player's units or
 * factories in it. Limits on what can be built are checked by the purchase itself.
 *
 * @param offer what can be bought, with the costs
 * @param units the player's units, and enemies in the player's territories
 * @param unitsToPlace units the player got without buying them, which take up room to place
 * @param factories the player's territories where the player has a unit that can produce others,
 *     with their production
 */
public record PurchaseSituation(
    Map<ProductionRule, IntegerMap<Resource>> offer,
    IntegerMap<Resource> resources,
    Map<Territory, Set<Unit>> units,
    Set<Unit> unitsToPlace,
    Map<Territory, Integer> factories) {

  public static PurchaseSituation of(final GameData data, final GamePlayer player) {
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      final Map<ProductionRule, IntegerMap<Resource>> offer = new HashMap<>();
      if (player.getProductionFrontier() != null) {
        for (final ProductionRule rule : player.getProductionFrontier().getRules()) {
          offer.put(rule, new IntegerMap<>(rule.getCosts()));
        }
      }
      final Predicate<Unit> isOwn = Matches.unitIsOwnedBy(player);
      final Predicate<Unit> isOwnOrEnemy = isOwn.or(Matches.enemyUnit(player));
      final Map<Territory, Set<Unit>> units = new HashMap<>();
      final Map<Territory, Integer> factories = new HashMap<>();
      for (final Territory territory : data.getMap().getTerritories()) {
        final boolean isOwnTerritory = territory.isOwnedBy(player);
        final Set<Unit> relevant =
            new HashSet<>(territory.getMatches(isOwnTerritory ? isOwnOrEnemy : isOwn));
        if (!relevant.isEmpty()) {
          units.put(territory, relevant);
        }
        if (isOwnTerritory && territory.anyUnitsMatch(isOwn.and(Matches.unitCanProduceUnits()))) {
          factories.put(territory, TerritoryAttachment.getProduction(territory));
        }
      }
      return new PurchaseSituation(
          offer,
          player.getResources().getResourcesCopy(),
          units,
          new HashSet<>(player.getUnits()),
          factories);
    }
  }
}
