package games.strategy.triplea.delegate;

import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.Unit;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.Constants;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.triplea.java.collections.IntegerMap;

final class PurchaseDelegateTest {
  private final GameData data = TestMapGameData.WW2V3_1941.getGameData();
  private final GamePlayer germans = data.getPlayerList().getPlayerId("Germans");
  private final PurchaseDelegate delegate = (PurchaseDelegate) data.getDelegate("purchase");

  @BeforeEach
  void startGermanPurchase() {
    final IDelegateBridge bridge = newDelegateBridge(germans);
    advanceToStep(bridge, "germanPurchase");
    delegate.setDelegateBridgeAndPlayer(bridge);
    delegate.start();
  }

  @Test
  void negativeUnitCountsCanNotBeUsedToBuyMoreThanThePlayerHas() {
    final int startingPus = germans.getResources().getQuantity(Constants.PUS);
    final int unitsBefore = germans.getUnitCollection().size();
    final IntegerMap<ProductionRule> purchase = new IntegerMap<>();
    purchase.put(data.getProductionRuleList().getProductionRule("buyInfantry"), -10);
    // the negative infantry would pay for the armour beyond what the player can afford
    purchase.put(data.getProductionRuleList().getProductionRule("buyArmour"), startingPus / 5 + 6);

    assertThat(delegate.purchase(purchase))
        .isEqualTo(I18n.text("rules.PurchaseDelegate.negativeQuantity"));

    assertThat(germans.getResources().getQuantity(Constants.PUS)).isEqualTo(startingPus);
    assertThat(germans.getUnitCollection().size()).isEqualTo(unitsBefore);
  }

  @Test
  void negativeRepairCountsCanNotGivePusBack() {
    final Unit factory =
        data.getMap().getTerritoryOrThrow("Germany").getUnitCollection().stream()
            .filter(Matches.unitCanProduceUnits())
            .findFirst()
            .orElseThrow();
    factory.setUnitDamage(6);
    final int startingPus = germans.getResources().getQuantity(Constants.PUS);
    final IntegerMap<RepairRule> repair = new IntegerMap<>();
    repair.put(germans.getRepairFrontier().getRules().get(0), -6);

    assertThat(delegate.purchaseRepair(Map.of(factory, repair)))
        .isEqualTo(I18n.text("rules.PurchaseDelegate.negativeQuantity"));

    assertThat(germans.getResources().getQuantity(Constants.PUS)).isEqualTo(startingPus);
    assertThat(factory.getUnitDamage()).isEqualTo(6);
  }
}
