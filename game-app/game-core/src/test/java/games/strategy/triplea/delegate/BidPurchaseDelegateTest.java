package games.strategy.triplea.delegate;

import static games.strategy.triplea.Constants.PUS;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.export.GameDataExporter;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.player.PlayerBridge;
import games.strategy.triplea.ai.weak.WeakAi;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.triplea.io.IoUtils;
import org.triplea.java.collections.IntegerMap;
import org.triplea.map.data.elements.PropertyList;

/** The Germans of Global 1940 have a bid of 10 PUs and a factory with damage of 4. */
class BidPurchaseDelegateTest extends AbstractClientSettingTestCase {
  private static final int INFANTRY_COST = 3;

  private final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
  private final int startingPus = germans(gameData).getResources().getQuantity(PUS);
  private BidPurchaseDelegate delegate;

  @BeforeEach
  void startBid() {
    gameData.getProperties().getEditablePropertiesByName().get("Germans bid").setValueIfValid(10);
    damagedFactory(gameData).setUnitDamage(4);
    delegate = startBid(gameData);
  }

  private static BidPurchaseDelegate startBid(final GameData data) {
    final BidPurchaseDelegate delegate = (BidPurchaseDelegate) data.getDelegate("bid");
    delegate.setDelegateBridgeAndPlayer(newDelegateBridge(germans(data)));
    delegate.start();
    return delegate;
  }

  private static GamePlayer germans(final GameData data) {
    return data.getPlayerList().getPlayerId("Germans");
  }

  private static Unit damagedFactory(final GameData data) {
    return data.getMap().getTerritoryOrThrow("Germany").getUnits().stream()
        .filter(unit -> unit.getType().getName().equals("factory_major"))
        .findAny()
        .orElseThrow();
  }

  private String repairFactory() {
    final Unit factory = damagedFactory(gameData);
    final var repairRule =
        germans(gameData).getRepairFrontier().getRules().stream()
            .filter(rule -> rule.getAnyResultKey().equals(factory.getType()))
            .findAny()
            .orElseThrow();
    return delegate.purchaseRepair(Map.of(factory, IntegerMap.of(Map.of(repairRule, 4))));
  }

  private static IntegerMap<ProductionRule> infantry(final GameData data, final int count) {
    return IntegerMap.of(
        Map.of(data.getProductionRuleList().getProductionRule("buyInfantry"), count));
  }

  private int pusGained() {
    return germans(gameData).getResources().getQuantity(PUS) - startingPus;
  }

  @Test
  void unitsCannotBeBoughtWithTheBidSpentOnRepairs() {
    assertThat(repairFactory()).isNull();

    assertThat(BidPurchaseDelegate.getBidLeft(gameData, germans(gameData)).getQuantity(PUS))
        .as("PUs that the window offers")
        .isEqualTo(6);
    assertThat(delegate.purchase(infantry(gameData, 3)))
        .as("9 PUs of units, with 6 left")
        .isEqualTo(I18n.text("rules.PurchaseDelegate.notEnoughResources"));
    assertThat(delegate.purchase(infantry(gameData, 2))).isNull();
  }

  @Test
  void playerKeepsWhatIsLeftAfterRepairsAndUnits() {
    repairFactory();
    delegate.purchase(infantry(gameData, 1));
    delegate.end();

    assertThat(pusGained()).isEqualTo(10 - 4 - INFANTRY_COST);
  }

  @Test
  void bidSpentBeforeSavingStaysSpent() throws Exception {
    repairFactory();
    final GameData loaded =
        IoUtils.readFromMemory(gameData.toBytes(), GameDataManager::loadGame).orElseThrow();

    assertThat(startBid(loaded).purchase(infantry(loaded, 3)))
        .isEqualTo(I18n.text("rules.PurchaseDelegate.notEnoughResources"));
  }

  @Test
  void bidLoweredBelowWhatWasSpentLeavesNothing() {
    repairFactory();
    gameData.getProperties().getEditablePropertiesByName().get("Germans bid").setValueIfValid(3);

    assertThat(delegate.delegateCurrentlyRequiresUserInput()).isFalse();
    delegate.end();
    assertThat(pusGained()).isZero();
  }

  /** The AI gets the seat when a save made after the repairs is loaded with other players. */
  @Test
  void aiBuysUnitsWithWhatTheRepairsLeft() {
    repairFactory();
    final PlayerBridge playerBridge = mock(PlayerBridge.class);
    when(playerBridge.getGameData()).thenReturn(gameData);
    when(playerBridge.getRemoteDelegate()).thenReturn(delegate);
    final WeakAi ai = new WeakAi("Germans");
    ai.initialize(playerBridge, germans(gameData));

    ai.start("germansBid");

    assertThat(BidPurchaseDelegate.getBidLeft(gameData, germans(gameData)).getQuantity(PUS))
        .as("the AI buys until it can't afford infantry")
        .isLessThan(INFANTRY_COST);
  }

  @Test
  void exportedMapDoesNotContainWhatWasSpent() {
    repairFactory();

    assertThat(
            GameDataExporter.convertToXmlModel(gameData, Path.of("map.xml"))
                .getPropertyList()
                .getProperties())
        .extracting(PropertyList.Property::getName)
        .isNotEmpty()
        .doesNotContain(BidPurchaseDelegate.BID_SPENT);
  }

  /** Some maps give a bid in several rounds. */
  @Test
  void nextBidIsWholeAgain() {
    delegate.purchase(infantry(gameData, 3));
    delegate.end();
    delegate.start();

    assertThat(delegate.purchase(infantry(gameData, 3))).isNull();
  }
}
