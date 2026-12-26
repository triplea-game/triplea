package games.strategy.triplea.delegate.remote;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.Unit;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.wire.ErrorResponse;
import games.strategy.net.Messengers;
import java.util.Map;
import org.triplea.java.collections.IntegerMap;

/** Sends the calls of a player to the purchase delegate as messages. */
class PurchaseDelegateMessages extends ForumPosterMessages implements IPurchaseDelegate {
  PurchaseDelegateMessages(
      final RemoteName delegate, final Messengers messengers, final GameData gameData) {
    super(delegate, messengers, gameData);
  }

  @Override
  public String purchase(final IntegerMap<ProductionRule> productionRules) {
    return ask(new PurchaseRequest(productionRules), ErrorResponse.TYPE).getError();
  }

  @Override
  public String purchaseRepair(final Map<Unit, IntegerMap<RepairRule>> productionRules) {
    return ask(new PurchaseRepairRequest(productionRules), ErrorResponse.TYPE).getError();
  }
}
