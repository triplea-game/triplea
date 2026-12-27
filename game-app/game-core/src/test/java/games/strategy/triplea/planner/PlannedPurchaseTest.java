package games.strategy.triplea.planner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.ResourceCollection;
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.Constants;
import games.strategy.triplea.attachments.UnitAttachment;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.triplea.java.collections.IntegerMap;

class PlannedPurchaseTest {
  private final GameData gameData = new GameData();
  private final Resource pus = new Resource(Constants.PUS, gameData);
  private final UnitType infantry = newUnitType("infantry", -1);
  private final UnitType factory = newUnitType("factory", 3);
  private final ProductionRule buyInfantry = newRule("buyInfantry", 3, infantry, 1);
  private final ProductionRule buyFactory = newRule("buyFactory", 10, factory, 1);

  private UnitType newUnitType(final String name, final int maxBuilt) {
    final UnitType type = new UnitType(name, gameData);
    final UnitAttachment attachment = mock(UnitAttachment.class);
    when(attachment.getMaxBuiltPerPlayer()).thenReturn(maxBuilt);
    type.addAttachment(Constants.UNIT_ATTACHMENT_NAME, attachment);
    return type;
  }

  private ProductionRule newRule(
      final String name, final int cost, final UnitType type, final int count) {
    final ProductionRule rule = new ProductionRule(name, gameData);
    rule.addCost(pus, cost);
    rule.addResult(type, count);
    return rule;
  }

  private PlannedPurchase limit(
      final Map<ProductionRule, Integer> planned,
      final List<ProductionRule> frontier,
      final int budget,
      final int ownedCount) {
    return PlannedPurchase.limit(
        new IntegerMap<>(planned),
        frontier,
        new ResourceCollection(gameData, new IntegerMap<>(Map.of(pus, budget))),
        type -> ownedCount);
  }

  @Test
  void aPurchaseThatFitsTheBudgetStaysWhole() {
    final PlannedPurchase purchase =
        limit(Map.of(buyInfantry, 2, buyFactory, 1), List.of(buyInfantry, buyFactory), 16, 0);

    assertThat(purchase.rules()).isEqualTo(new IntegerMap<>(Map.of(buyInfantry, 2, buyFactory, 1)));
    assertThat(purchase.leftOut().isEmpty()).isTrue();
  }

  @Test
  void whatTheBudgetDoesNotCoverIsLeftOut() {
    final PlannedPurchase purchase =
        limit(Map.of(buyInfantry, 2, buyFactory, 2), List.of(buyInfantry, buyFactory), 25, 0);

    assertThat(purchase.rules()).isEqualTo(new IntegerMap<>(Map.of(buyInfantry, 2, buyFactory, 1)));
    assertThat(purchase.leftOut()).isEqualTo(new IntegerMap<>(Map.of(factory, 1)));
  }

  @Test
  void rulesForTheSameUnitShareItsBuildLimit() {
    final ProductionRule buyTwoFactories = newRule("buyTwoFactories", 15, factory, 2);

    final PlannedPurchase purchase =
        limit(
            Map.of(buyFactory, 1, buyTwoFactories, 1),
            List.of(buyFactory, buyTwoFactories),
            100,
            1);

    assertThat(purchase.rules()).isEqualTo(new IntegerMap<>(Map.of(buyFactory, 1)));
    assertThat(purchase.leftOut()).isEqualTo(new IntegerMap<>(Map.of(factory, 2)));
  }

  @Test
  void aRuleThatThePlayerNoLongerHasIsLeftOut() {
    final PlannedPurchase purchase = limit(Map.of(buyFactory, 1), List.of(buyInfantry), 100, 0);

    assertThat(purchase.rules().isEmpty()).isTrue();
    assertThat(purchase.leftOut()).isEqualTo(new IntegerMap<>(Map.of(factory, 1)));
  }

  @Test
  void aCheaperRuleForTheSameUnitsReplacesThePlannedOne() {
    final ProductionRule buyCheapFactory = newRule("buyCheapFactory", 8, factory, 1);

    final PlannedPurchase purchase = limit(Map.of(buyFactory, 2), List.of(buyCheapFactory), 16, 0);

    assertThat(purchase.rules()).isEqualTo(new IntegerMap<>(Map.of(buyCheapFactory, 2)));
    assertThat(purchase.leftOut().isEmpty()).isTrue();
  }
}
