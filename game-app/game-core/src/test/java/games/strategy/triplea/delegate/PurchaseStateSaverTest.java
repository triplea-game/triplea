package games.strategy.triplea.delegate;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.serializer.GameDataOracle;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.triplea.java.collections.IntegerMap;

/**
 * Oracle-gated test for the {@link PurchaseStateSaver} reference implementation: it exercises the
 * whole foundation — the reference scheme (ProductionRule by name), the nested {@code superState}
 * blob fallback, and the full text save/load pipeline with a native delegate saver active.
 */
class PurchaseStateSaverTest {

  private final GameData gameData = TestMapGameData.REVISED.getGameData();

  private PurchaseExtendedDelegateState sampleState() {
    final ProductionRule rule =
        gameData.getProductionRuleList().getProductionRules().iterator().next();
    final IntegerMap<ProductionRule> pending = new IntegerMap<>();
    pending.put(rule, 3);

    final BaseDelegateState base = new BaseDelegateState();
    base.startBaseStepsFinished = true;
    base.endBaseStepsFinished = false;

    final PurchaseExtendedDelegateState state = new PurchaseExtendedDelegateState();
    state.superState = base;
    state.needToInitialize = true;
    state.pendingProductionRules = pending;
    return state;
  }

  @Test
  void saverRoundTripsState() {
    GameDataOracle.assertStateRoundTrips(new PurchaseStateSaver(), sampleState(), gameData);
  }

  @Test
  void saverKeepsRepairsAndPurchasesLeftForCombatMove() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer germans = ww2v3.getPlayerList().getPlayerId("Germans");
    final Unit factory =
        ww2v3.getMap().getTerritoryOrThrow("Germany").getUnitCollection().stream()
            .filter(Matches.unitCanProduceUnits())
            .findFirst()
            .orElseThrow();
    final IntegerMap<RepairRule> repair = new IntegerMap<>();
    repair.put(germans.getRepairFrontier().getRules().get(0), 2);
    final PurchaseExtendedDelegateState state = new PurchaseExtendedDelegateState();
    state.superState = new BaseDelegateState();
    state.pendingRepairs = Map.of(factory, repair);
    state.purchaseLeftForCombatMove = Set.of(germans);

    GameDataOracle.assertStateRoundTrips(new PurchaseStateSaver(), state, ww2v3);
    final PurchaseStateSaver saver = new PurchaseStateSaver();
    final GameRefResolver refs = new GameRefResolver(ww2v3);
    final PurchaseExtendedDelegateState read = saver.read(saver.write(state, refs), refs);
    assertThat(read.pendingRepairs).isEqualTo(Map.of(factory, repair));
    assertThat(read.purchaseLeftForCombatMove).containsExactly(germans);
  }

  @Test
  void fullTextSaveRoundTripsPurchaseDelegateNatively() {
    final PurchaseDelegate purchase = findPurchaseDelegate(gameData);
    purchase.loadState(sampleState());

    final GameData reloaded = GameDataOracle.assertReconstructs(gameData);

    assertThat(findPurchaseDelegate(reloaded)).isNotNull();
  }

  private static PurchaseDelegate findPurchaseDelegate(final GameData data) {
    return data.getDelegates().stream()
        .filter(PurchaseDelegate.class::isInstance)
        .map(PurchaseDelegate.class::cast)
        .findFirst()
        .orElseThrow(() -> new AssertionError("no PurchaseDelegate in fixture"));
  }
}
