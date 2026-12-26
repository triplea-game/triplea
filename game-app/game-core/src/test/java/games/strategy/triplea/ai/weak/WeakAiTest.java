package games.strategy.triplea.ai.weak;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.japan;
import static games.strategy.triplea.delegate.GameDataTestUtil.japanese;
import static games.strategy.triplea.delegate.GameDataTestUtil.japaneseInfantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.triplea.Constants;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.PurchaseDelegate;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WeakAiTest extends AbstractClientSettingTestCase {
  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();

  @BeforeEach
  void setUp() {
    ClientSetting.aiMovePauseDuration.setValue(0);
  }

  /// With 30 PUs, Germany can pay for 9 units of 3 PUs. The capital is repaired until it can place
  /// just over half of those (5), and the other factory until all that is still affordable can be
  /// placed (2 more).
  @Test
  void purchaseRepairsTheCapitalFirstAndThenTheOtherFactory() {
    final GamePlayer germans = germans(data);
    final Unit capitalFactory = factoryIn("Germany");
    final Unit otherFactory = factoryIn("Western Germany");
    capitalFactory.setUnitDamage(12);
    otherFactory.setUnitDamage(12);

    new WeakAi("Germans")
        .purchase(false, 30, startPurchase(germans, "germansPurchase"), data, germans);

    assertThat(capitalFactory.getUnitDamage()).isEqualTo(5);
    assertThat(otherFactory.getUnitDamage()).isEqualTo(8);
    assertThat(germans.getUnits()).isNotEmpty().allMatch(Matches.unitIsLand());
    assertThat(germans.getResources().getQuantity(Constants.PUS)).isLessThan(3);
  }

  @Test
  void bidOfAnIslandNationBuysOnlyLandUnits() {
    final GamePlayer british = british(data);
    final int pus = british.getResources().getQuantity(Constants.PUS);

    new WeakAi("British")
        .purchase(true, 20, startPurchase(british, "britishPurchase"), data, british);

    assertThat(british.getUnits()).isNotEmpty().allMatch(Matches.unitIsLand());
    assertThat(pus - british.getResources().getQuantity(Constants.PUS)).isBetween(18, 20);
  }

  /// The transports in 61 Sea Zone start the game loaded, 3 steps from an empty enemy territory.
  /// Those in 51 Sea Zone are only 2 steps from one, but come earlier in the list of territories.
  @Test
  void alternativeAmphibRouteIsTheShortestOne() {
    final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer japanese = japanese(gameData);
    addTo(territory("51 Sea Zone", gameData), infantry(gameData).create(1, japanese));

    final var route = WeakAi.getAlternativeAmphibRoute(japanese, gameData).orElseThrow();

    assertThat(route.getStart()).isEqualTo(territory("51 Sea Zone", gameData));
    assertThat(route.numberOfSteps()).isEqualTo(2);
  }

  @Test
  void loadsUnitsOntoShipsButNotOntoAirTransportAtSea() {
    final GameData gameData = TestMapGameData.TWW.getGameData();
    final GamePlayer japan = japan(gameData);
    final UnitType airTransport =
        gameData.getUnitTypeList().getUnitTypeOrThrow("japaneseAirTransport");
    // The sea zone next to the capital Tokyo, with one Japanese transport
    addTo(territory("99 Sea Zone", gameData), airTransport.create(1, japan));
    addTo(territory("Tokyo", gameData), japaneseInfantry(gameData).create(5, japan));

    final var moves = WeakAi.calculateTransportLoad(gameData, japan);

    assertThat(moves).hasSize(1);
    assertThat(moves.get(0).getUnitsToSeaTransports().values())
        .isNotEmpty()
        .allMatch(Matches.unitIsSeaTransport());
  }

  @Test
  void leavesUnitsThatCannotBeTransportedAshore() {
    final GameData gameData = TestMapGameData.TWW.getGameData();
    final GamePlayer japan = japan(gameData);
    final Territory tokyo = territory("Tokyo", gameData);
    final UnitType entrenchment =
        gameData.getUnitTypeList().getUnitTypeOrThrow("japaneseEntrenchment");
    final List<Unit> infantry = japaneseInfantry(gameData).create(1, japan);
    removeFrom(tokyo, tokyo.getUnits());
    addTo(tokyo, entrenchment.create(1, japan));
    addTo(tokyo, infantry);

    final var moves = WeakAi.calculateTransportLoad(gameData, japan);

    assertThat(moves).hasSize(1);
    assertThat(moves.get(0).getUnits()).containsExactlyElementsOf(infantry);
  }

  private Unit factoryIn(final String territory) {
    return territory(territory, data).getMatches(Matches.unitCanProduceUnits()).get(0);
  }

  private PurchaseDelegate startPurchase(final GamePlayer player, final String step) {
    final IDelegateBridge bridge = newDelegateBridge(player);
    advanceToStep(bridge, step);
    final PurchaseDelegate delegate = (PurchaseDelegate) data.getDelegate("purchase");
    delegate.setDelegateBridgeAndPlayer(bridge);
    delegate.start();
    return delegate;
  }
}
