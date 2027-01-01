package games.strategy.triplea.delegate;

import static games.strategy.triplea.Constants.PUS;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.purchaseDelegate;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.NamedAttachable;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.ResourceCollection;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.GameDataUtils;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.triplea.java.collections.IntegerMap;

/** In this game infantry cost 3 PUs, and a repaired point of factory damage costs 1 PU. */
class PurchaseDelegateTest extends AbstractClientSettingTestCase {
  private final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
  private final GamePlayer germans = germans(gameData);
  private final IDelegateBridge bridge = newDelegateBridge(germans);
  private final int pusBefore = germans.getResources().getQuantity(PUS);

  private PurchaseDelegate startPurchase() {
    advanceToStep(bridge, "germanPurchase");
    final PurchaseDelegate delegate = purchaseDelegate(gameData);
    delegate.setDelegateBridgeAndPlayer(bridge);
    delegate.start();
    return delegate;
  }

  private ProductionRule rule(final String name) {
    return gameData.getProductionRuleList().getProductionRule(name);
  }

  private RepairRule repairRule() {
    return germans.getRepairFrontier().getRules().get(0);
  }

  private Unit damagedFactory(final String territoryName) {
    final Territory territory = territory(territoryName, gameData);
    final Unit factory =
        territory.getUnitCollection().getMatches(Matches.unitCanBeDamaged()).get(0);
    gameData.performChange(
        ChangeFactory.bombingUnitDamage(IntegerMap.of(Map.of(factory, 5)), List.of(territory)));
    return factory;
  }

  private void assertNothingChanged() {
    verify(bridge, never()).addChange(any());
    assertThat(germans.getResources().getQuantity(PUS)).isEqualTo(pusBefore);
    assertThat(germans.getUnits()).isEmpty();
  }

  @Test
  void purchaseIsRefusedWhenACountIsNegative() {
    final IntegerMap<ProductionRule> order =
        IntegerMap.of(Map.of(rule("buyInfantry"), -10, rule("buyArmour"), 1));

    assertThat(startPurchase().purchase(order)).isNotNull();

    assertNothingChanged();
  }

  @Test
  void purchaseIsRefusedWhenTheRuleIsNotInTheFrontierOfThePlayer() {
    final IntegerMap<ProductionRule> order =
        IntegerMap.of(Map.of(rule("buyTransportShipyards"), 1));

    assertThat(startPurchase().purchase(order)).isNotNull();

    assertNothingChanged();
  }

  @Test
  void ruleWithCountZeroBuysNothing() {
    final IntegerMap<ProductionRule> order =
        IntegerMap.of(Map.of(rule("buyInfantry"), 2, rule("buyTransport"), 0));

    assertThat(startPurchase().purchase(order)).isNull();

    assertThat(germans.getResources().getQuantity(PUS)).isEqualTo(pusBefore - 6);
    assertThat(germans.getUnits())
        .extracting(unit -> unit.getType().getName())
        .containsExactly("infantry", "infantry");
  }

  @Test
  void freeUnitsAreLimitedToWhatThePurchaseWindowOffers() {
    final Resource pus = gameData.getResourceList().getResourceOrThrow(PUS);
    final var free =
        new ProductionRule(
            "buyMedal",
            gameData,
            new IntegerMap<>(Map.<NamedAttachable, Integer>of(pus, 0)),
            new IntegerMap<>(Map.of(pus, 0)));
    gameData.getProductionRuleList().addProductionRule(free);
    germans.getProductionFrontier().addRule(free);
    final PurchaseDelegate delegate = startPurchase();

    assertThat(delegate.purchase(IntegerMap.of(Map.of(free, ResourceCollection.MAX_FIT_VALUE))))
        .isNull();
    assertThat(delegate.purchase(IntegerMap.of(Map.of(free, ResourceCollection.MAX_FIT_VALUE + 1))))
        .isEqualTo(
            I18n.text(
                "rules.PurchaseDelegate.tooManyAtOnce",
                ResourceCollection.MAX_FIT_VALUE,
                "buyMedal"));
  }

  @Test
  void emptyPurchaseIsAccepted() {
    assertThat(startPurchase().purchase(new IntegerMap<>())).isNull();
  }

  /** A client sends its own copy of a repair rule. */
  @Test
  void repairWithACopyOfTheRuleIsAccepted() {
    final Unit factory = damagedFactory("Germany");
    final IntegerMap<RepairRule> sentByClient =
        GameDataUtils.translateIntoOtherGameData(IntegerMap.of(Map.of(repairRule(), 5)), gameData);
    assertThat(sentByClient.minKey()).isNotSameAs(repairRule());

    assertThat(startPurchase().purchaseRepair(Map.of(factory, sentByClient))).isNull();

    assertThat(factory.getUnitDamage()).isZero();
    assertThat(germans.getResources().getQuantity(PUS)).isEqualTo(pusBefore - 5);
  }

  @Test
  void repairIsRefusedWhenACountIsNegative() {
    final Unit factory = damagedFactory("Germany");

    assertThat(
            startPurchase()
                .purchaseRepair(Map.of(factory, IntegerMap.of(Map.of(repairRule(), -10)))))
        .isNotNull();

    assertNothingChanged();
  }

  @Test
  void repairIsRefusedWhenTheRuleHasOtherCostsThanTheRuleInTheFrontier() {
    final Unit factory = damagedFactory("Germany");
    final RepairRule freeRepair =
        new RepairRule(
            repairRule().getName(), gameData, repairRule().getResults(), new IntegerMap<>());

    assertThat(
            startPurchase().purchaseRepair(Map.of(factory, IntegerMap.of(Map.of(freeRepair, 5)))))
        .isNotNull();

    assertNothingChanged();
    assertThat(factory.getUnitDamage()).isEqualTo(5);
  }

  @Test
  void repairIsRefusedWhenTheFactoryBelongsToAnotherPlayer() {
    final Unit factory = damagedFactory("United Kingdom");
    assertThat(factory.getOwner()).isEqualTo(british(gameData));

    assertThat(
            startPurchase().purchaseRepair(Map.of(factory, IntegerMap.of(Map.of(repairRule(), 5)))))
        .isNotNull();

    assertNothingChanged();
    assertThat(factory.getUnitDamage()).isEqualTo(5);
  }

  @Test
  void repairIsRefusedWhenItsTotalCostIsAboveTheLargestInt() {
    final Unit factory = damagedFactory("Germany");
    final Unit secondFactory = factory.getType().create(germans);
    final IntegerMap<RepairRule> repairs = IntegerMap.of(Map.of(repairRule(), Integer.MAX_VALUE));

    assertThat(startPurchase().purchaseRepair(Map.of(factory, repairs, secondFactory, repairs)))
        .isEqualTo(I18n.text("rules.PurchaseDelegate.notEnoughResources"));

    assertNothingChanged();
  }

  @Test
  void bidMayBuyFromTheFrontierOfThePlayer() {
    gameData.getProperties().getEditablePropertiesByName().get("Germans bid").setValueIfValid(9);
    advanceToStep(bridge, "germanBid");
    final PurchaseDelegate delegate = (PurchaseDelegate) gameData.getDelegate("bid");
    delegate.setDelegateBridgeAndPlayer(bridge);
    delegate.start();

    assertThat(delegate.purchase(IntegerMap.of(Map.of(rule("buyInfantry"), 3)))).isNull();

    assertThat(germans.getUnits()).hasSize(3);
    assertThat(germans.getResources().getQuantity(PUS)).isEqualTo(pusBefore);
  }
}
