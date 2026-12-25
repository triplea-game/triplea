package games.strategy.triplea.delegate;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.Unit;
import java.io.Serializable;
import java.util.Map;
import java.util.Set;
import org.triplea.java.collections.IntegerMap;

class PurchaseExtendedDelegateState implements Serializable {
  private static final long serialVersionUID = 2326864364534284490L;

  Serializable superState;
  // add other variables here:
  boolean needToInitialize;
  IntegerMap<ProductionRule> pendingProductionRules;
  Map<Unit, IntegerMap<RepairRule>> pendingRepairs;
  Set<GamePlayer> purchaseLeftForCombatMove;
}
