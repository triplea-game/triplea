package games.strategy.triplea.delegate;

import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.ResourceCollection;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.triplea.Constants;
import java.io.Serializable;
import org.triplea.java.collections.IntegerMap;

/** Logic for purchasing units when bid mode is active. */
public class BidPurchaseDelegate extends PurchaseDelegate {
  /** Game property that tells the clients what the current bid step has cost so far. */
  public static final String BID_SPENT = "Bid Spent";

  private static int getBidAmount(final GameState data, final GamePlayer currentPlayer) {
    final String propertyName = currentPlayer.getName() + " bid";
    return data.getProperties().get(propertyName, 0);
  }

  public static boolean doesPlayerHaveBid(final GameState data, final GamePlayer player) {
    return getBidAmount(data, player) != 0;
  }

  /** What the player can still spend in the current bid step. */
  public static ResourceCollection getBidLeft(final GameData data, final GamePlayer player) {
    final ResourceCollection bidLeft = new ResourceCollection(data);
    // TODO: allow bids to have more than just PUs
    // The map options of a loaded save can be edited, so the bid may be less than what was spent.
    bidLeft.addResource(
        data.getResourceList().getResourceOrThrow(Constants.PUS),
        Math.max(0, getBidAmount(data, player) - data.getProperties().get(BID_SPENT, 0)));
    return bidLeft;
  }

  @Override
  public boolean delegateCurrentlyRequiresUserInput() {
    if (!doesPlayerHaveBid(getData(), player)) {
      return false;
    }
    return ((player.getProductionFrontier() != null
                && !player.getProductionFrontier().getRules().isEmpty())
            || (player.getRepairFrontier() != null
                && !player.getRepairFrontier().getRules().isEmpty()))
        && canWePurchaseOrRepair();
  }

  @Override
  protected boolean canWePurchaseOrRepair() {
    final ResourceCollection bidCollection = getBidLeft(getData(), player);
    if (player.getProductionFrontier() != null
        && player.getProductionFrontier().getRules() != null) {
      for (final ProductionRule rule : player.getProductionFrontier().getRules()) {
        if (bidCollection.has(rule.getCosts())) {
          return true;
        }
      }
    }
    if (player.getRepairFrontier() != null && player.getRepairFrontier().getRules() != null) {
      for (final RepairRule rule : player.getRepairFrontier().getRules()) {
        if (bidCollection.has(rule.getCosts())) {
          return true;
        }
      }
    }
    return false;
  }

  @Override
  protected boolean canAfford(final IntegerMap<Resource> costs, final GamePlayer player) {
    return getBidLeft(getData(), player).has(costs);
  }

  @Override
  protected String removeFromPlayer(
      final IntegerMap<Resource> resources, final CompositeChange change) {
    final Resource pus = getData().getResourceList().getResourceOrThrow(Constants.PUS);
    final int cost = resources.getInt(pus);
    final int spent = getData().getProperties().get(BID_SPENT, 0) + cost;
    change.add(ChangeFactory.setProperty(BID_SPENT, spent, getData()));
    return (getBidLeft(getData(), player).getQuantity(pus) - cost) + " PU unused";
  }

  @Override
  public void end() {
    super.end();
    final Resource pus = getData().getResourceList().getResourceOrThrow(Constants.PUS);
    final int unspent = getBidLeft(getData(), player).getQuantity(pus);
    if (unspent != 0) {
      bridge
          .getHistoryWriter()
          .startEvent(player.getName() + " retains " + unspent + " PUS not spent in bid phase");
      bridge.addChange(ChangeFactory.changeResourcesChange(player, pus, unspent));
    }
    bridge.addChange(ChangeFactory.setProperty(BID_SPENT, null, getData()));
  }

  @Override
  public Serializable saveState() {
    final BidPurchaseExtendedDelegateState state = new BidPurchaseExtendedDelegateState();
    state.superState = super.saveState();
    return state;
  }

  @Override
  public void loadState(final Serializable state) {
    super.loadState(((BidPurchaseExtendedDelegateState) state).superState);
  }
}
