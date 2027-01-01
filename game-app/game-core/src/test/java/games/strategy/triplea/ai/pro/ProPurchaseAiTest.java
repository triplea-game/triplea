package games.strategy.triplea.ai.pro;

import static com.google.common.base.Preconditions.checkNotNull;
import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.americans;
import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.artillery;
import static games.strategy.triplea.delegate.GameDataTestUtil.battleship;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.carrier;
import static games.strategy.triplea.delegate.GameDataTestUtil.chinese;
import static games.strategy.triplea.delegate.GameDataTestUtil.factory;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.japanese;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.ProductionFrontier;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.ProductionRuleList;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.data.properties.IEditableProperty;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.player.PlayerBridge;
import games.strategy.triplea.Constants;
import games.strategy.triplea.ai.AiRandom;
import games.strategy.triplea.ai.pro.data.ProPlaceTerritory;
import games.strategy.triplea.ai.pro.data.ProPurchaseOption;
import games.strategy.triplea.ai.pro.data.ProPurchaseOptionMap;
import games.strategy.triplea.ai.pro.data.ProPurchaseTerritory;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.delegate.AbstractMoveDelegate;
import games.strategy.triplea.delegate.GameDataTestUtil;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.PlaceDelegate;
import games.strategy.triplea.delegate.PurchaseDelegate;
import games.strategy.triplea.delegate.TechAdvance;
import games.strategy.triplea.delegate.TechTracker;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.sonatype.goodies.prefs.memory.MemoryPreferences;
import org.triplea.java.collections.IntegerMap;

public class ProPurchaseAiTest {
  private ProAi proAi;
  private GameData gameData;
  private PurchaseDelegate purchaseDelegate;
  private GamePlayer gamePlayer;

  @BeforeEach
  void seedAiRandom() {
    final Random random = new Random(1);
    AiRandom.setSource(() -> random);
  }

  @AfterEach
  void restoreAiRandom() {
    AiRandom.setSource(null);
  }

  @Test
  public void testShouldSaveUpForAFleet() {
    setupShouldSaveUpForAFleetTest();

    /* Issue 11093: (https://github.com/triplea-game/triplea/issues/11093)
      This issue happens during execution of ProPurchaseAi.shouldSaveUpForAFleet when the IntegerMap<Resource> maxShipCost
      is not reassigned while looping over seaDefenseOptions and an UnsupportedOperationException is thrown later when
      multiplyAllValuesBy is called by the map. This is because the underlying implementation used by maxShipCost is the
      immutable one from the original initialization call to IntegerMap.of(), since it was not reassigned in the loop. To
      remediate this issue the original initialization of the maxShipCost IntegerMap should be done by calling the
      IntegerMap constructor which will initialize the map to be a mutable LinkedHashMap implementation. This way the
      underlying implementation will always be a mutable Map implementation, whether maxShipCost is reassigned or not.
    */
    Assertions.assertDoesNotThrow(
        () -> proAi.purchase(false, 20, purchaseDelegate, gameData, gamePlayer));
  }

  /// Pact of Steel 2 Chinese gain `placementAnySeaZone` once an ally holds Japan, letting them
  /// place ships next to any land they own; Kwangtung has no factory.
  @Test
  void placePutsShipsNextToLandWithoutFactoryUnderPlacementAnySeaZone() throws Exception {
    final GameData pos2GameData = TestMapGameData.PACT_OF_STEEL_2.getGameData();
    final GamePlayer chinese = checkNotNull(chinese(pos2GameData));
    chinese.getRulesAttachment().getPropertyOrThrow("placementAnySeaZone").setValue(true);
    final Territory kwangtung = territory("Kwangtung", pos2GameData);
    removeFrom(kwangtung, kwangtung.getUnits());
    pos2GameData.performChange(ChangeFactory.changeOwner(kwangtung, chinese));
    final List<Unit> transports = transport(pos2GameData).create(2, chinese);
    pos2GameData.performChange(ChangeFactory.addUnits(chinese, transports));
    final IDelegateBridge bridge = newDelegateBridge(chinese);
    advanceToStep(bridge, "chinesePlace");
    final PlaceDelegate placeDelegate = new PlaceDelegate();
    placeDelegate.initialize("place");
    placeDelegate.setDelegateBridgeAndPlayer(bridge);
    placeDelegate.start();
    final PlayerBridge playerBridgeMock = Mockito.mock(PlayerBridge.class);
    when(playerBridgeMock.getGameData()).thenReturn(pos2GameData);
    ClientSetting.setPreferences(new MemoryPreferences());
    ClientSetting.aiMovePauseDuration.setValue(0);
    final ProAi chineseAi = new ProAi("Test Name", "Test Player Label");
    chineseAi.initialize(playerBridgeMock, chinese);

    chineseAi.place(false, placeDelegate, pos2GameData, chinese);

    assertThat(territory("59 Sea Zone", pos2GameData).getUnits()).containsAll(transports);
  }

  /// Issue 14457: a factory left in the player's pool can only go to land without a factory.
  @Test
  void placePutsUnplacedFactoryInTerritoryWithoutFactory() throws Exception {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer germans = germans(ww2v3);
    final List<Unit> factories = factory(ww2v3).create(1, germans);
    ww2v3.performChange(ChangeFactory.addUnits(germans, factories));
    final IDelegateBridge bridge = newDelegateBridge(germans);
    advanceToStep(bridge, "germanPlace");
    final PlaceDelegate placeDelegate = new PlaceDelegate();
    placeDelegate.initialize("place");
    placeDelegate.setDelegateBridgeAndPlayer(bridge);
    placeDelegate.start();
    final PlayerBridge playerBridgeMock = Mockito.mock(PlayerBridge.class);
    when(playerBridgeMock.getGameData()).thenReturn(ww2v3);
    ClientSetting.setPreferences(new MemoryPreferences());
    ClientSetting.aiMovePauseDuration.setValue(0);
    final ProAi germanAi = new ProAi("Test Name", "Test Player Label");
    germanAi.initialize(playerBridgeMock, germans);

    germanAi.place(false, placeDelegate, ww2v3, germans);

    assertThat(germans.getUnits()).doesNotContainAnyElementsOf(factories);
  }

  @Test
  void placesTogetherTheCarriersThatWaitingPlanesNeed() throws Exception {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer japanese = japanese(ww2v3);
    final Territory zone = territory("62 Sea Zone", ww2v3);
    removeFrom(zone, zone.getUnits());
    addTo(zone, fighter(ww2v3).create(4, japanese));
    final List<Unit> bought = new ArrayList<>(transport(ww2v3).create(1, japanese));
    bought.addAll(carrier(ww2v3).create(2, japanese));
    ww2v3.performChange(ChangeFactory.addUnits(japanese, bought));
    final IDelegateBridge bridge = newDelegateBridge(japanese);
    advanceToStep(bridge, "japanesePlace");
    final PlaceDelegate placeDelegate = new PlaceDelegate();
    placeDelegate.initialize("place");
    placeDelegate.setDelegateBridgeAndPlayer(bridge);
    placeDelegate.start();
    final PlayerBridge playerBridge = Mockito.mock(PlayerBridge.class);
    when(playerBridge.getGameData()).thenReturn(ww2v3);
    ClientSetting.setPreferences(new MemoryPreferences());
    ClientSetting.aiMovePauseDuration.setValue(0);
    final ProAi ai = new ProAi("Test Name", "Test Player Label");
    ai.initialize(playerBridge, japanese);

    ai.place(false, placeDelegate, ww2v3, japanese);

    assertThat(zone.getUnits()).containsAll(bought);
  }

  /// Two factories place one carrier each, and the four waiting planes need both. What is left
  /// over goes to Manchuria's zone first.
  @Test
  void placesTogetherTheCarriersOfTwoFactoriesThatShareASeaZone() throws Exception {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer japanese = japanese(ww2v3);
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
    }
    final Territory zone = territory("61 Sea Zone", ww2v3);
    final List<Territory> factories =
        List.of(territory("Kiangsu", ww2v3), territory("Formosa", ww2v3));
    addTo(zone, fighter(ww2v3).create(4, japanese));
    factories.forEach(t -> addTo(t, factory(ww2v3).create(1, japanese)));
    addTo(territory("Manchuria", ww2v3), factory(ww2v3).create(1, japanese));
    final List<Unit> bought = carrier(ww2v3).create(2, japanese);
    ww2v3.performChange(ChangeFactory.addUnits(japanese, bought));
    final IDelegateBridge bridge = newDelegateBridge(japanese);
    advanceToStep(bridge, "japanesePlace");
    final PlaceDelegate placeDelegate = new PlaceDelegate();
    placeDelegate.initialize("place");
    placeDelegate.setDelegateBridgeAndPlayer(bridge);
    placeDelegate.start();
    final PlayerBridge playerBridge = Mockito.mock(PlayerBridge.class);
    when(playerBridge.getGameData()).thenReturn(ww2v3);
    ClientSetting.setPreferences(new MemoryPreferences());
    ClientSetting.aiMovePauseDuration.setValue(0);
    final ProAi ai = new ProAi("Test Name", "Test Player Label");
    ai.initialize(playerBridge, japanese);
    ai.prepareData(ww2v3);
    ai.getProData().initializeSimulation(ai, ww2v3, japanese);
    final Map<Territory, ProPurchaseTerritory> planned = new LinkedHashMap<>();
    for (final Territory factory : factories) {
      final ProPurchaseTerritory purchase = new ProPurchaseTerritory(factory, ww2v3, japanese, 1);
      purchase.getCanPlaceTerritories().stream()
          .filter(place -> place.getTerritory().equals(zone))
          .forEach(place -> place.getPlaceUnits().add(bought.get(planned.size())));
      planned.put(factory, purchase);
    }

    try {
      new ProPurchaseAi(ai).place(planned, placeDelegate);
    } finally {
      ai.stopGame();
    }

    assertThat(zone.getUnits()).containsAll(bought);
  }

  @Test
  void mostHitPointsPerPuPicksInfantryOverArmourAndFighters() {
    final List<ProPurchaseOption> options = germanLandAndAirOptions();

    assertThat(ProPurchaseAi.mostHitPointsPerPu(options))
        .hasValueSatisfying(o -> assertThat(o.getUnitType().getName()).isEqualTo("infantry"));
  }

  /// Infantry is 1/2 for 3 PUs: artillery adds 1 firepower for 1 PU, armour 3 for 2 and a fighter
  /// 4 for 7, so armour is the best upgrade per PU.
  @Test
  void firepowerGainPerPuRanksArmourAboveArtilleryAndFighterForInfantry() {
    final List<ProPurchaseOption> options = germanLandAndAirOptions();
    final ProPurchaseOption infantry = option(options, "infantry");

    final double armour = ProPurchaseAi.firepowerGainPerPu(option(options, "armour"), infantry);
    final double artillery =
        ProPurchaseAi.firepowerGainPerPu(option(options, "artillery"), infantry);
    final double fighter = ProPurchaseAi.firepowerGainPerPu(option(options, "fighter"), infantry);

    assertThat(armour).isEqualTo(1.5);
    assertThat(artillery).isEqualTo(1.0);
    assertThat(fighter).isEqualTo(4.0 / 7);
  }

  @Test
  void firepowerGainPerPuIsZeroForADowngrade() {
    final List<ProPurchaseOption> options = germanLandAndAirOptions();

    assertThat(
            ProPurchaseAi.firepowerGainPerPu(
                option(options, "infantry"), option(options, "armour")))
        .isZero();
  }

  /// Artillery attacks at 2 and lifts an infantry from 1 to 2, so it adds 3 attack: more than the
  /// two infantry it replaces, and as much as an armour for 1 PU less.
  @Test
  void artilleryReplacesInfantryOrArmourInAnInfantryStack() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final List<Unit> stack = infantry(ww2v3).create(10, germans(ww2v3));

    assertThat(isAttackSupportSwap("artillery", "infantry", 1, stack, List.of())).isTrue();
    assertThat(isAttackSupportSwap("artillery", "infantry", 2, stack, List.of())).isTrue();
    assertThat(isAttackSupportSwap("artillery", "infantry", 4, stack, List.of())).isFalse();
    assertThat(isAttackSupportSwap("artillery", "armour", 1, stack, List.of())).isTrue();
    assertThat(isAttackSupportSwap("armour", "infantry", 1, stack, List.of())).isFalse();
  }

  @Test
  void artilleryDoesNotJoinAStackWhenSomeIsThereOrBoughtOrTheStackIsSmall() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final List<Unit> infantry = infantry(ww2v3).create(10, germans(ww2v3));
    final List<Unit> artillery = artillery(ww2v3).create(1, germans(ww2v3));
    final List<Unit> supported = new ArrayList<>(infantry);
    supported.addAll(artillery);

    assertThat(isAttackSupportSwap("artillery", "infantry", 1, supported, List.of())).isFalse();
    assertThat(isAttackSupportSwap("artillery", "infantry", 1, infantry, artillery)).isFalse();
    assertThat(isAttackSupportSwap("artillery", "infantry", 1, infantry.subList(0, 4), List.of()))
        .isFalse();
  }

  private static boolean isAttackSupportSwap(
      final String support,
      final String current,
      final int replaced,
      final List<Unit> stack,
      final List<Unit> allBought) {
    final List<ProPurchaseOption> options = germanLandAndAirOptions();
    return ProPurchaseAi.isAttackSupportSwap(
        option(options, support),
        option(options, current),
        replaced,
        stack,
        allBought,
        stack.getFirst().getOwner());
  }

  /// The German infantry two moves from Russia makes Beta defend it ahead of time, with all 30 PUs
  /// in infantry. It can't attack next turn, so the last 3 become an artillery and an armour.
  @Test
  void betaTradesInfantryForAnArtilleryAndAnArmourWhereItStillHolds() {
    assertThat(russianPurchaseAgainstGermanInfantry("East Poland", 21))
        .containsExactlyInAnyOrderEntriesOf(Map.of("infantry", 7L, "artillery", 1L, "armour", 1L));
  }

  /// Eastern Ukraine is next to Russia.
  @Test
  void betaKeepsAllItsInfantryWhereItDoesNotHold() {
    assertThat(russianPurchaseAgainstGermanInfantry("Eastern Ukraine", 60))
        .containsExactlyEntriesOf(Map.of("infantry", 10L));
  }

  private static Map<String, Long> russianPurchaseAgainstGermanInfantry(
      final String from, final int germanInfantry) {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer russians = russians(ww2v3);
    final GamePlayer germans = germans(ww2v3);
    final Territory russia = territory("Russia", ww2v3);
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (t.isOwnedBy(russians) && !t.equals(russia)) {
        t.setOwner(germans);
      }
    }
    // Slots for 30 PUs of infantry
    ww2v3.performChange(
        ChangeFactory.attachmentPropertyChange(
            TerritoryAttachment.get(russia).orElseThrow(), 10, "production"));
    addTo(russia, factory(ww2v3).create(1, russians));
    addTo(russia, infantry(ww2v3).create(2, russians));
    addTo(territory(from, ww2v3), infantry(ww2v3).create(germanInfantry, germans));
    final IDelegateBridge bridge = newDelegateBridge(russians);
    advanceToStep(bridge, "russianPurchase");
    final PurchaseDelegate purchase = (PurchaseDelegate) ww2v3.getDelegate("purchase");
    purchase.setDelegateBridgeAndPlayer(bridge);
    ClientSetting.setPreferences(new MemoryPreferences());
    final ProAi beta = new ProAi("Test Name", "Test Player Label", true);
    beta.prepareData(ww2v3);
    beta.getProData().initializeSimulation(beta, ww2v3, russians);

    try {
      new ProPurchaseAi(beta).purchase(purchase, ww2v3);
    } finally {
      beta.stopGame();
    }

    return russians.getUnits().stream()
        .collect(Collectors.groupingBy(u -> u.getType().getName(), Collectors.counting()));
  }

  /// Italy already has 20 fighters; with no air preference Beta's leftover PUs buy land units.
  @Test
  void betaDoesNotSpendLeftoverPusOnAir() {
    setupShouldSaveUpForAFleetTest(new ProAi("Test Name", "Test Player Label", true));
    final Territory italy = territory("Italy", gameData);
    final List<Unit> fighters =
        gameData.getUnitTypeList().getUnitTypeOrThrow("fighter").create(20, gamePlayer);
    gameData.performChange(ChangeFactory.addUnits(italy, fighters));

    try {
      proAi.purchase(false, 16, purchaseDelegate, gameData, gamePlayer);
    } finally {
      proAi.stopGame();
    }

    assertThat(gamePlayer.getUnits()).isNotEmpty().noneMatch(Matches.unitIsAir());
  }

  /// The German infantry next to both factories takes either one, and the infantry behind it makes
  /// Beta buy 4 infantry for Russia up front. That holds Russia, so the other 12 PUs belong to the
  /// Caucasus.
  @Test
  void betaDoesNotBuyItsCapitalsDefenceTwice() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer russians = russians(ww2v3);
    final GamePlayer germans = germans(ww2v3);
    final Territory russia = territory("Russia", ww2v3);
    final Territory caucasus = territory("Caucasus", ww2v3);
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (t.isOwnedBy(russians) && !t.equals(russia) && !t.equals(caucasus)) {
        t.setOwner(germans);
      }
    }
    addTo(russia, factory(ww2v3).create(1, russians));
    addTo(russia, infantry(ww2v3).create(2, russians));
    addTo(caucasus, factory(ww2v3).create(1, russians));
    addTo(territory("Eastern Ukraine", ww2v3), infantry(ww2v3).create(5, germans));
    addTo(territory("East Poland", ww2v3), infantry(ww2v3).create(9, germans));
    final Resource pus = ww2v3.getResourceList().getResourceOrThrow(Constants.PUS);
    ww2v3.performChange(ChangeFactory.changeResourcesChange(russians, pus, -6));
    final IDelegateBridge bridge = newDelegateBridge(russians);
    advanceToStep(bridge, "russianPurchase");
    final PurchaseDelegate purchase = (PurchaseDelegate) ww2v3.getDelegate("purchase");
    purchase.setDelegateBridgeAndPlayer(bridge);
    ClientSetting.setPreferences(new MemoryPreferences());
    final ProAi beta = new ProAi("Test Name", "Test Player Label", true);
    beta.prepareData(ww2v3);
    beta.getProData().initializeSimulation(beta, ww2v3, russians);

    final Map<Territory, ProPurchaseTerritory> bought;
    try {
      bought = new ProPurchaseAi(beta).purchase(purchase, ww2v3);
    } finally {
      beta.stopGame();
    }

    assertThat(bought.get(caucasus).getCanPlaceTerritories().getFirst().getPlaceUnits())
        .hasSizeGreaterThanOrEqualTo(3);
  }

  private static List<ProPurchaseOption> germanLandAndAirOptions() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final ProPurchaseOptionMap optionMap = new ProPurchaseOptionMap(germans(ww2v3), ww2v3);
    final List<ProPurchaseOption> options = new ArrayList<>(optionMap.getLandOptions());
    options.addAll(optionMap.getAirOptions());
    return options;
  }

  private static ProPurchaseOption option(
      final List<ProPurchaseOption> options, final String unitType) {
    return options.stream()
        .filter(o -> o.getUnitType().getName().equals(unitType))
        .findFirst()
        .orElseThrow();
  }

  @Test
  void tradeFighterIsAFighterThatCanFlyToTheFrontAndBack() {
    final List<ProPurchaseOption> options = germanLandAndAirOptions();
    options.removeIf(o -> !o.isAir());

    assertThat(ProPurchaseAi.bestTradeFighter(options, 2))
        .hasValueSatisfying(o -> assertThat(o.getUnitType().getName()).isEqualTo("fighter"));
    assertThat(ProPurchaseAi.bestTradeFighter(options, 3)).isEmpty();
  }

  /// Before the first turn, Germans in Poland and Finland are 3 territories from Russia.
  @Test
  void onlyRussiaOfTheAlliedPowersHasALandFrontAtItsCapital() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();

    assertThat(landFront(russians(ww2v3), "Russia"))
        .extracting(Territory::getName)
        .contains("Poland", "Finland");
    assertThat(landFront(british(ww2v3), "United Kingdom")).isEmpty();
    assertThat(landFront(americans(ww2v3), "Eastern United States")).isEmpty();
  }

  private static Collection<Territory> landFront(final GamePlayer player, final String capital) {
    final GameData data = player.getData();
    return ProPurchaseAi.landFront(data.getMap(), player, territory(capital, data));
  }

  /// The PUs would otherwise all go to infantry: there are slots for 6.
  @Test
  void betaBuysOneTradeFighterForAPlayerWithALandFront() {
    final GameData ww2v3 = russiaFacingGermanTanks(3);

    purchaseInfantryAndFightersForRussia(ww2v3, 18);

    assertThat(russians(ww2v3).getMatches(Matches.unitIsAir())).hasSize(1);
    assertThat(russians(ww2v3).getMatches(Matches.unitIsLand())).hasSize(2);
  }

  /// The fighter is too far away to reach the front, and still counts.
  @Test
  void betaBuysNoTradeFighterForAPlayerThatOwnsOne() {
    final GameData ww2v3 = russiaFacingGermanTanks(3);
    addTo(territory("Buryatia S.S.R.", ww2v3), fighter(ww2v3).create(1, russians(ww2v3)));

    purchaseInfantryAndFightersForRussia(ww2v3, 18);

    assertThat(russians(ww2v3).getUnits()).hasSize(6).noneMatch(Matches.unitIsAir());
  }

  /// The capital's 6 slots take 18 PUs and don't save it. The other 16 pay for a fighter in the
  /// Caucasus, which the tanks can't reach.
  @Test
  void betaBuysNoTradeFighterWhileItsCapitalCannotBeHeld() {
    final GameData ww2v3 = russiaFacingGermanTanks(60);

    purchaseInfantryAndFightersForRussia(ww2v3, 34);

    assertThat(russians(ww2v3).getUnits()).hasSize(10).noneMatch(Matches.unitIsAir());
  }

  /// The tanks are in Archangel, next to Russia and its 10 infantry. Russia (6 slots) and the
  /// Caucasus (4) have factories, and there are no other units on the map.
  private static GameData russiaFacingGermanTanks(final int tanks) {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer russians = russians(ww2v3);
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
    }
    final Territory russia = territory("Russia", ww2v3);
    addTo(russia, factory(ww2v3).create(1, russians));
    addTo(russia, infantry(ww2v3).create(10, russians));
    addTo(territory("Caucasus", ww2v3), factory(ww2v3).create(1, russians));
    final Territory archangel = territory("Archangel", ww2v3);
    archangel.setOwner(germans(ww2v3));
    addTo(archangel, armour(ww2v3).create(tanks, germans(ww2v3)));
    return ww2v3;
  }

  private static void purchaseInfantryAndFightersForRussia(
      final GameData ww2v3, final int pusToSpend) {
    final GamePlayer russians = russians(ww2v3);
    setPus(russians, pusToSpend);
    final ProductionRuleList rules = ww2v3.getProductionRuleList();
    russians.setProductionFrontier(
        new ProductionFrontier(
            "infantry and fighters",
            ww2v3,
            List.of(
                rules.getProductionRule("buyInfantry"), rules.getProductionRule("buyFighter"))));
    final IDelegateBridge bridge = newDelegateBridge(russians);
    advanceToStep(bridge, "russianPurchase");
    final PurchaseDelegate purchase = (PurchaseDelegate) ww2v3.getDelegate("purchase");
    purchase.setDelegateBridgeAndPlayer(bridge);
    ClientSetting.setPreferences(new MemoryPreferences());
    final ProAi beta = new ProAi("Test Name", "Test Player Label", true);
    beta.prepareData(ww2v3);
    beta.getProData().initializeSimulation(beta, ww2v3, russians);

    try {
      new ProPurchaseAi(beta).purchase(purchase, ww2v3);
    } finally {
      beta.stopGame();
    }
  }

  @Test
  void leftoverAirKeepsFightersAndDropsBombers() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer germans = ww2v3.getPlayerList().getPlayerId("Germans");
    final List<ProPurchaseOption> airOptions =
        new ProPurchaseOptionMap(germans, ww2v3).getAirOptions();
    assertThat(airOptions).extracting(o -> o.getUnitType().getName()).contains("fighter", "bomber");

    final List<ProPurchaseOption> leftoverAir = ProPurchaseAi.withoutBomberLikeAir(airOptions);

    assertThat(leftoverAir).extracting(o -> o.getUnitType().getName()).contains("fighter");
    assertThat(leftoverAir).extracting(o -> o.getUnitType().getName()).doesNotContain("bomber");
  }

  /// 60 British tanks next to Germany are more than any purchase can hold, by the capital clock's
  /// count. The clock often calls a capital lost that isn't, so Beta defends it anyway.
  @Test
  void betaBuysGroundDefenceWhenCapitalLooksLost() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer germans = germans(ww2v3);
    final GamePlayer british = british(ww2v3);
    final Territory northwestEurope = territory("Northwestern Europe", ww2v3);
    ww2v3.performChange(ChangeFactory.addUnits(northwestEurope, armour(ww2v3).create(60, british)));
    final PurchaseDelegate purchase = (PurchaseDelegate) ww2v3.getDelegate("purchase");
    purchase.setDelegateBridgeAndPlayer(newDelegateBridge(germans));
    final PlayerBridge playerBridge = Mockito.mock(PlayerBridge.class);
    when(playerBridge.getGameData()).thenReturn(ww2v3);
    ClientSetting.setPreferences(new MemoryPreferences());
    final ProAi beta = new ProAi("Test Name", "Test Player Label", true);
    beta.initialize(playerBridge, germans);

    try {
      beta.purchase(false, 40, purchase, ww2v3, germans);
    } finally {
      // The battle calculator is shared by every ProAi; leave no game data behind for other tests.
      beta.stopGame();
    }

    assertThat(germans.getUnits()).hasSize(10).noneMatch(Matches.unitIsAir());
  }

  @Test
  void repairsAsMuchAsThePusPayFor() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final Unit factory = damageFactory(territory("Germany", ww2v3), 20);

    repairForGermany(ww2v3, 18);

    assertThat(factory.getUnitDamage()).isEqualTo(2);
    assertThat(germans(ww2v3).getResources().getQuantity(Constants.PUS)).isZero();
  }

  @Test
  void repairsShareThePusBetweenFactories() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final Territory france = territory("France", ww2v3);
    addTo(france, factory(ww2v3).create(1, germans(ww2v3)));
    final Unit frenchFactory = damageFactory(france, 10);
    final Unit germanFactory = damageFactory(territory("Germany", ww2v3), 10);

    repairForGermany(ww2v3, 15);

    assertThat(frenchFactory.getUnitDamage() + germanFactory.getUnitDamage()).isEqualTo(5);
    assertThat(germans(ww2v3).getResources().getQuantity(Constants.PUS)).isZero();
  }

  /// Each repair fixes 2 damage for 1 PU, so 5 damage takes 3 of them.
  @Test
  void repairsThatFixSeveralDamageAreNotPaidOncePerDamage() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer germans = germans(ww2v3);
    final Unit factory = damageFactory(territory("Germany", ww2v3), 5);
    germans.getRepairFrontier().getRules().getFirst().addResult(factory(ww2v3), 2);

    repairForGermany(ww2v3, 18);

    assertThat(factory.getUnitDamage()).isZero();
    assertThat(germans.getResources().getQuantity(Constants.PUS)).isEqualTo(15);
  }

  /// Each repair fixes 2 damage for 3 PUs and a tech token. There are PUs for 7 of them, but tokens
  /// for only 4.
  @Test
  void repairsStayWithinEveryResourceTheirRuleCosts() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer germans = germans(ww2v3);
    final Unit factory = damageFactory(territory("Germany", ww2v3), 20);
    final Resource pus = ww2v3.getResourceList().getResourceOrThrow(Constants.PUS);
    final Resource tokens = ww2v3.getResourceList().getResourceOrThrow(Constants.TECH_TOKENS);
    final var rule = germans.getRepairFrontier().getRules().getFirst();
    rule.addResult(factory(ww2v3), 2);
    rule.addCost(pus, 3);
    rule.addCost(tokens, 1);
    ww2v3.performChange(ChangeFactory.changeResourcesChange(germans, tokens, 4));

    repairForGermany(ww2v3, 21);

    assertThat(factory.getUnitDamage()).isEqualTo(12);
    assertThat(germans.getResources().getQuantity(pus)).isEqualTo(9);
    assertThat(germans.getResources().getQuantity(tokens)).isZero();
  }

  /// Improved factories halve the price of repairs.
  @Test
  void repairsUseTheTechDiscount() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer germans = germans(ww2v3);
    final Unit factory = damageFactory(territory("Germany", ww2v3), 20);
    TechTracker.addAdvance(
        germans,
        newDelegateBridge(germans),
        ww2v3
            .getTechnologyFrontier()
            .getAdvanceByProperty(TechAdvance.TECH_PROPERTY_INCREASED_FACTORY_PRODUCTION));

    repairForGermany(ww2v3, 9);

    assertThat(factory.getUnitDamage()).isEqualTo(2);
  }

  private static Unit damageFactory(final Territory territory, final int damage) {
    final Unit factory = territory.getMatches(Matches.unitCanBeDamaged()).getFirst();
    final IntegerMap<Unit> hits = new IntegerMap<>();
    hits.put(factory, damage);
    territory.getData().performChange(ChangeFactory.bombingUnitDamage(hits, List.of(territory)));
    return factory;
  }

  private static void repairForGermany(final GameData ww2v3, final int pusToSpend) {
    final GamePlayer germans = germans(ww2v3);
    setPus(germans, pusToSpend);
    final PurchaseDelegate purchase = (PurchaseDelegate) ww2v3.getDelegate("purchase");
    purchase.setDelegateBridgeAndPlayer(newDelegateBridge(germans));
    new ProPurchaseAi(new ProAi("Test Name", "Test Player Label"))
        .repair(pusToSpend, purchase, ww2v3, germans);
  }

  private static void setPus(final GamePlayer player, final int amount) {
    final Resource pus = player.getData().getResourceList().getResourceOrThrow(Constants.PUS);
    player
        .getData()
        .performChange(
            ChangeFactory.changeResourcesChange(
                player, pus, amount - player.getResources().getQuantity(pus)));
  }

  /// The held infantry fills 5 of Russia's 6 slots. Swapping it for a fighter gives no PUs back.
  @Test
  void upgradesDoNotSpendTheCostOfHeldUnits() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final List<Unit> held = infantry(ww2v3).create(5, russians(ww2v3));

    purchaseForRussia(
        ww2v3, held, 12, List.of("buyInfantry", "buyArtillery", "buyArmour", "buyFighter"));

    assertThat(russians(ww2v3).getUnits()).hasSize(6).containsAll(held);
  }

  /// After an infantry for the last slot, 10 PUs are left. Giving up one of the held tanks doesn't
  /// pay for a factory.
  @Test
  void factoriesDoNotSpendTheCostOfHeldUnits() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final List<Unit> held = armour(ww2v3).create(5, russians(ww2v3));
    ww2v3
        .getProductionRuleList()
        .getProductionRule("buyArmour")
        .addCost(ww2v3.getResourceList().getResourceOrThrow(Constants.PUS), 14);

    purchaseForRussia(ww2v3, held, 13, List.of("buyInfantry", "buyArmour", "buyFactory"));

    assertThat(russians(ww2v3).getUnits()).hasSize(6).containsAll(held);
  }

  @Test
  void infantryIsNotUpgradedWhereItFallsAnyway() {
    assertThat(fightersBoughtForCaucasusAgainst(20)).isEmpty();
  }

  @Test
  void infantryIsUpgradedWhereItHolds() {
    assertThat(fightersBoughtForCaucasusAgainst(1)).isNotEmpty();
  }

  /// The Caucasus has the only factory, with 4 slots, and 30 PUs pay for more than infantry.
  private static List<Unit> fightersBoughtForCaucasusAgainst(final int germanTanks) {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
    }
    addTo(territory("Caucasus", ww2v3), factory(ww2v3).create(1, russians(ww2v3)));
    addTo(territory("Ukraine", ww2v3), armour(ww2v3).create(germanTanks, germans(ww2v3)));

    buyForRussia(ww2v3, 30, List.of("buyInfantry", "buyFighter"), true);

    return russians(ww2v3).getMatches(Matches.unitIsAir());
  }

  /// Russia has one factory, with 6 slots, and there are no other units on the map.
  private static void purchaseForRussia(
      final GameData ww2v3,
      final List<Unit> held,
      final int pusToSpend,
      final List<String> productionRules) {
    final GamePlayer russians = russians(ww2v3);
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
    }
    addTo(territory("Russia", ww2v3), factory(ww2v3).create(1, russians));
    ww2v3.performChange(ChangeFactory.addUnits(russians, held));
    buyForRussia(ww2v3, pusToSpend, productionRules, false);
  }

  private static void buyForRussia(
      final GameData ww2v3,
      final int pusToSpend,
      final List<String> productionRules,
      final boolean beta) {
    final GamePlayer russians = russians(ww2v3);
    setPus(russians, pusToSpend);
    final ProductionRuleList rules = ww2v3.getProductionRuleList();
    russians.setProductionFrontier(
        new ProductionFrontier(
            "test", ww2v3, productionRules.stream().map(rules::getProductionRule).toList()));
    final IDelegateBridge bridge = newDelegateBridge(russians);
    advanceToStep(bridge, "russianPurchase");
    final PurchaseDelegate purchase = (PurchaseDelegate) ww2v3.getDelegate("purchase");
    purchase.setDelegateBridgeAndPlayer(bridge);
    ClientSetting.setPreferences(new MemoryPreferences());
    final ProAi ai = new ProAi("Test Name", "Test Player Label", beta);
    ai.prepareData(ww2v3);
    ai.getProData().initializeSimulation(ai, ww2v3, russians);

    try {
      new ProPurchaseAi(ai).purchase(purchase, ww2v3);
    } finally {
      ai.stopGame();
    }
  }

  /// Russia's 4 slots take less than half of its PUs, this turn and the next.
  @Test
  void betaBuysAFactoryAtTheFrontWhenItsSlotsKeepLimitingTheBuy() {
    final GameData ww2v3 = russiaWithFourSlotsNextToTheCaucasusFront();
    leaveTheAxisOnlyEasternUkraine(ww2v3);

    assertThat(factoriesBought(ww2v3, russians(ww2v3), 40, true))
        .containsExactly(territory("Caucasus", ww2v3));
  }

  @Test
  void betaBuysNoFactoryForPusThatNextTurnsIncomeWillNotRepeat() {
    final GameData ww2v3 = russiaWithFourSlotsNextToTheCaucasusFront();
    leaveTheAxisOnlyEasternUkraine(ww2v3);
    final GamePlayer russians = russians(ww2v3);
    ww2v3.getMap().getTerritoriesOwnedBy(russians).stream()
        .filter(t -> !Set.of("Russia", "Caucasus").contains(t.getName()))
        .forEach(t -> t.setOwner(americans(ww2v3)));
    turnOffNationalObjectives(ww2v3);

    assertThat(factoriesBought(ww2v3, russians, 40, true)).isEmpty();
  }

  /// Russia's objectives pay 15 PUs a turn here, on top of the 8 its two territories produce.
  @Test
  void betaBuysAFactoryForPusThatNationalObjectivesRepeat() {
    final GameData ww2v3 = russiaWithFourSlotsNextToTheCaucasusFront();
    leaveTheAxisOnlyEasternUkraine(ww2v3);
    final GamePlayer russians = russians(ww2v3);
    ww2v3.getMap().getTerritoriesOwnedBy(russians).stream()
        .filter(t -> !Set.of("Russia", "Caucasus").contains(t.getName()))
        .forEach(t -> t.setOwner(americans(ww2v3)));

    assertThat(factoriesBought(ww2v3, russians, 40, true))
        .containsExactly(territory("Caucasus", ww2v3));
  }

  /// 8 tanks beat the 6 infantry in the Caucasus, but not together with the 20 next door.
  @Test
  void betaBuysAFactoryThatTheArmyNextDoorGuards() {
    assertThat(factoriesBoughtWithTwentyInfantryIn("Kazakh S.S.R.")).containsExactly("Caucasus");
  }

  @Test
  void betaBuysNoFactoryThatOnlyTheGarrisonOfAnotherOneCouldGuard() {
    assertThat(factoriesBoughtWithTwentyInfantryIn("Russia")).isEmpty();
  }

  private static List<String> factoriesBoughtWithTwentyInfantryIn(final String territory) {
    final GameData ww2v3 = russiaWithFourSlotsNextToTheCaucasusFront();
    leaveTheAxisOnlyEasternUkraine(ww2v3);
    addTo(territory("Eastern Ukraine", ww2v3), armour(ww2v3).create(8, germans(ww2v3)));
    addTo(territory(territory, ww2v3), infantry(ww2v3).create(20, russians(ww2v3)));

    return factoriesBought(ww2v3, russians(ww2v3), 40, true).stream()
        .map(Territory::getName)
        .toList();
  }

  @Test
  void betaBuysNoFactoryForSlotsBehindOneWithFreeSlots() {
    final GameData ww2v3 = russiaWithTenMoreSlotsNextTurn();
    leaveTheAxisOnlyEasternUkraine(ww2v3);
    turnOffNationalObjectives(ww2v3);

    assertThat(factoriesBought(ww2v3, russians(ww2v3), 40, true)).isEmpty();
  }

  /// Karelia, taken this turn, stands empty, and the tank can drive into it.
  @Test
  void betaBuysAFactoryWhenTheFreeSlotsAreInOneTheEnemyRetakes() {
    final GameData ww2v3 = russiaWithTenMoreSlotsNextTurn();
    leaveTheAxisOnlyEasternUkraine(ww2v3);
    turnOffNationalObjectives(ww2v3);
    addTo(territory("Eastern Ukraine", ww2v3), armour(ww2v3).create(1, germans(ww2v3)));

    assertThat(factoriesBought(ww2v3, russians(ww2v3), 40, true))
        .containsExactly(territory("Caucasus", ww2v3));
  }

  /// East Poland is as near to the Germans in Romania as the Caucasus, but has fewer slots.
  @Test
  void betaBuysAFactoryWhenTheOneAtTheFrontHasFewSlots() {
    final GameData ww2v3 = russiaWithFourSlotsNextToTheCaucasusFront();
    leaveTheAxisOnlyEasternUkraine(ww2v3);
    final GamePlayer russians = russians(ww2v3);
    territory("Eastern Ukraine", ww2v3).setOwner(russians);
    territory("Bulgaria Romania", ww2v3).setOwner(germans(ww2v3));
    final Territory eastPoland = territory("East Poland", ww2v3);
    eastPoland.setOwner(russians);
    setProduction(eastPoland, 2);
    addTo(eastPoland, factory(ww2v3).create(1, russians));
    addTo(territory("Caucasus", ww2v3), infantry(ww2v3).create(10, russians));

    assertThat(factoriesBought(ww2v3, russians, 40, true))
        .containsExactly(territory("Caucasus", ww2v3));
  }

  /// With many enemy territories in reach by land, the free slots elsewhere don't matter.
  @Test
  void betaBuysAStrategicFactoryWhereStockHardDoes() {
    for (final boolean beta : List.of(true, false)) {
      final GameData ww2v3 = russiaWithTenMoreSlotsNextTurn();

      assertThat(factoriesBought(ww2v3, russians(ww2v3), 40, beta))
          .containsExactly(territory("Caucasus", ww2v3));
    }
  }

  /// Next turn's income is high enough, and the army in Archangel large enough, for a second one.
  @Test
  void betaBuysOneFactoryATurn() {
    final GameData ww2v3 = russiaWithFourSlotsNextToTheCaucasusFront();
    setProduction(territory("Novosibirsk", ww2v3), 40);
    final Territory archangel = territory("Archangel", ww2v3);
    setProduction(archangel, 3);
    addTo(archangel, infantry(ww2v3).create(8, russians(ww2v3)));
    territory("Karelia S.S.R.", ww2v3).setOwner(germans(ww2v3));

    assertThat(factoriesBought(ww2v3, russians(ww2v3), 80, true)).hasSize(1);
  }

  /// Russia captured the factory in Karelia this turn, so nothing can be placed there yet.
  private static GameData russiaWithTenMoreSlotsNextTurn() {
    final GameData ww2v3 = russiaWithFourSlotsNextToTheCaucasusFront();
    final Territory karelia = territory("Karelia S.S.R.", ww2v3);
    setProduction(karelia, 10);
    addTo(karelia, factory(ww2v3).create(1, russians(ww2v3)));
    AbstractMoveDelegate.getBattleTracker(ww2v3).getConquered().add(karelia);
    return ww2v3;
  }

  /// India has an army that a factory would serve, but the PUs go into ships first.
  @Test
  void betaBuysNoFactoryWithPusItWantsForShips() {
    final GameData ww2v3 = britainFacingOneGermanBomber();
    addTo(territory("India", ww2v3), infantry(ww2v3).create(20, british(ww2v3)));

    purchaseForBritain(ww2v3, 43, true);

    assertThat(british(ww2v3).getUnits())
        .anyMatch(Matches.unitIsSea())
        .noneMatch(Matches.unitIsConstruction());
  }

  /// Only Russia has a factory. The Germans own Eastern Ukraine, next to the Caucasus, and nobody
  /// has units except 2 Russian infantry in Russia and 6 in the Caucasus.
  private static GameData russiaWithFourSlotsNextToTheCaucasusFront() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer russians = russians(ww2v3);
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
    }
    final Territory russia = territory("Russia", ww2v3);
    setProduction(russia, 4);
    addTo(russia, factory(ww2v3).create(1, russians));
    addTo(russia, infantry(ww2v3).create(2, russians));
    addTo(territory("Caucasus", ww2v3), infantry(ww2v3).create(6, russians));
    territory("Eastern Ukraine", ww2v3).setOwner(germans(ww2v3));
    return ww2v3;
  }

  /// So few enemy territories make no factory strategic, which leaves it to the slots.
  private static void leaveTheAxisOnlyEasternUkraine(final GameData ww2v3) {
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      if (t.getOwner().isAtWar(russians(ww2v3)) && !t.getName().equals("Eastern Ukraine")) {
        t.setOwner(british(ww2v3));
      }
    }
  }

  @SuppressWarnings("unchecked")
  private static void turnOffNationalObjectives(final GameData gameData) {
    ((IEditableProperty<Boolean>)
            gameData
                .getProperties()
                .getEditablePropertiesByName()
                .get(Constants.NATIONAL_OBJECTIVES))
        .setValue(false);
  }

  private static void setProduction(final Territory territory, final int production) {
    territory
        .getData()
        .performChange(
            ChangeFactory.attachmentPropertyChange(
                TerritoryAttachment.get(territory).orElseThrow(), production, "production"));
  }

  private static List<Territory> factoriesBought(
      final GameData gameData, final GamePlayer player, final int pusToSpend, final boolean beta) {
    setPus(player, pusToSpend);
    final IDelegateBridge bridge = newDelegateBridge(player);
    advanceToStep(
        bridge, player.getName().toLowerCase(Locale.ROOT).replaceAll("s$", "") + "Purchase");
    final PurchaseDelegate purchase = (PurchaseDelegate) gameData.getDelegate("purchase");
    purchase.setDelegateBridgeAndPlayer(bridge);
    ClientSetting.setPreferences(new MemoryPreferences());
    final ProAi ai = new ProAi("Test Name", "Test Player Label", beta);
    ai.prepareData(gameData);
    ai.getProData().initializeSimulation(ai, gameData, player);

    final Map<Territory, ProPurchaseTerritory> bought;
    try {
      bought = new ProPurchaseAi(ai).purchase(purchase, gameData);
    } finally {
      ai.stopGame();
    }

    return bought.values().stream()
        .flatMap(ppt -> ppt.getCanPlaceTerritories().stream())
        .filter(place -> place.getPlaceUnits().stream().anyMatch(Matches.unitIsConstruction()))
        .map(ProPlaceTerritory::getTerritory)
        .toList();
  }

  @Test
  void waitingFightersFillOnlyTheFreeDeckAndSkipBombers() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer germans = germans(ww2v3);
    final Territory germany = territory("Germany", ww2v3);
    removeFrom(germany, germany.getUnits());
    final List<Unit> fighters = fighter(ww2v3).create(3, germans);
    ww2v3.performChange(ChangeFactory.addUnits(germany, fighters));
    ww2v3.performChange(
        ChangeFactory.addUnits(germany, GameDataTestUtil.bomber(ww2v3).create(2, germans)));
    final Territory seaZone = territory("5 Sea Zone", ww2v3);

    assertThat(ProPurchaseAi.findWaitingFighters(ww2v3, germans, seaZone, 2)).hasSize(2);
    assertThat(ProPurchaseAi.findWaitingFighters(ww2v3, germans, seaZone, 100))
        .containsAll(fighters)
        .extracting(u -> u.getType().getName())
        .containsOnly("fighter");
    assertThat(ProPurchaseAi.findWaitingFighters(ww2v3, germans, seaZone, 0)).isEmpty();
  }

  /// The German infantry next to Russia and behind it makes Beta buy 4 defenders up front, and
  /// infantry, its pick, may only grow by 1. The engine rejects a whole purchase over a limit.
  @Test
  void betaDefendsItsCapitalWithinTheBuildLimit() throws Exception {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer russians = russians(ww2v3);
    final GamePlayer germans = germans(ww2v3);
    final Territory russia = territory("Russia", ww2v3);
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (t.isOwnedBy(russians) && !t.equals(russia)) {
        t.setOwner(germans);
      }
    }
    addTo(russia, factory(ww2v3).create(1, russians));
    addTo(russia, infantry(ww2v3).create(2, russians));
    addTo(territory("Eastern Ukraine", ww2v3), infantry(ww2v3).create(5, germans));
    addTo(territory("East Poland", ww2v3), infantry(ww2v3).create(9, germans));
    infantry(ww2v3).getUnitAttachment().getPropertyOrThrow("maxBuiltPerPlayer").setValue(3);
    final IDelegateBridge bridge = newDelegateBridge(russians);
    advanceToStep(bridge, "russianPurchase");
    final PurchaseDelegate purchase = (PurchaseDelegate) ww2v3.getDelegate("purchase");
    purchase.setDelegateBridgeAndPlayer(bridge);
    ClientSetting.setPreferences(new MemoryPreferences());
    final ProAi beta = new ProAi("Test Name", "Test Player Label", true);
    beta.prepareData(ww2v3);
    beta.getProData().initializeSimulation(beta, ww2v3, russians);

    try {
      new ProPurchaseAi(beta).purchase(purchase, ww2v3);
    } finally {
      // The battle calculator is shared by every ProAi; leave no game data behind for other tests.
      beta.stopGame();
    }

    assertThat(russians.getUnits()).hasSizeGreaterThan(1);
    assertThat(russians.getMatches(Matches.unitIsOfType(infantry(ww2v3))))
        .hasSizeLessThanOrEqualTo(1);
  }

  /// The German infantry next to Russia and behind it makes Beta need 6 infantry there up front.
  /// Infantry comes in pairs, so that takes 3 purchases.
  @Test
  void betaBuysItsCapitalsWholeDefenceFromRulesThatGiveSeveralUnits() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer russians = russians(ww2v3);
    final GamePlayer germans = germans(ww2v3);
    final Territory russia = territory("Russia", ww2v3);
    final Territory caucasus = territory("Caucasus", ww2v3);
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (t.isOwnedBy(russians) && !t.equals(russia) && !t.equals(caucasus)) {
        t.setOwner(germans);
      }
    }
    addTo(russia, factory(ww2v3).create(1, russians));
    addTo(russia, infantry(ww2v3).create(2, russians));
    addTo(caucasus, factory(ww2v3).create(1, russians));
    addTo(territory("Eastern Ukraine", ww2v3), infantry(ww2v3).create(5, germans));
    addTo(territory("East Poland", ww2v3), infantry(ww2v3).create(14, germans));
    final Resource pus = ww2v3.getResourceList().getResourceOrThrow(Constants.PUS);
    ww2v3.performChange(ChangeFactory.changeResourcesChange(russians, pus, -6));
    final ProductionRule infantryPair =
        ww2v3.getProductionRuleList().getProductionRule("buyInfantry");
    infantryPair.addResult(infantry(ww2v3), 2);
    infantryPair.addCost(pus, 6);
    final IDelegateBridge bridge = newDelegateBridge(russians);
    advanceToStep(bridge, "russianPurchase");
    final PurchaseDelegate purchase = (PurchaseDelegate) ww2v3.getDelegate("purchase");
    purchase.setDelegateBridgeAndPlayer(bridge);
    ClientSetting.setPreferences(new MemoryPreferences());
    final ProAi beta = new ProAi("Test Name", "Test Player Label", true);
    beta.prepareData(ww2v3);
    beta.getProData().initializeSimulation(beta, ww2v3, russians);

    final Map<Territory, ProPurchaseTerritory> bought;
    try {
      bought = new ProPurchaseAi(beta).purchase(purchase, ww2v3);
    } finally {
      beta.stopGame();
    }

    assertThat(bought.get(russia).getCanPlaceTerritories().getFirst().getPlaceUnits())
        .hasSizeGreaterThanOrEqualTo(6);
  }

  @Test
  void stockHardBanksPusWhileSavingUpForAFleet() {
    final GamePlayer british = purchaseForBritainBlockadedByGermanFleet(false, 0);

    assertThat(british.getResources().getQuantity(Constants.PUS)).isGreaterThan(50);
  }

  @Test
  void stockHardDoesNotSaveUpForAFleetThatCouldCarryNobody() throws Exception {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    for (final UnitType type : ww2v3.getUnitTypeList()) {
      if (Matches.unitTypeIsLand().test(type)) {
        type.getUnitAttachment().getPropertyOrThrow("transportCost").setValue(-1);
      }
    }

    final GamePlayer british = purchaseForBritainBlockadedByGermanFleet(ww2v3, false, 0);

    assertThat(british.getResources().getQuantity(Constants.PUS)).isLessThan(50);
  }

  @Test
  void betaFillsItsSlotsWhileSavingUpForAFleet() {
    final GamePlayer british = purchaseForBritainBlockadedByGermanFleet(true, 0);

    assertThat(british.getMatches(Matches.unitIsNotConstruction())).hasSize(8);
  }

  @Test
  void betaBuysFightersForItsCarriersWhereTroopsCannotLeaveByLand() {
    final GamePlayer british = purchaseForBritainBlockadedByGermanFleet(true, 20);

    assertThat(british.getUnits())
        .filteredOn(Matches.unitIsAir())
        .hasSizeGreaterThanOrEqualTo(6)
        .allMatch(u -> u.getType().getName().equals("fighter"));
  }

  @Test
  void fighterRoomIsTwiceTheCarrierCapacityLessTheFightersOwnedAndBought() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer british = british(ww2v3);
    final int before = ProPurchaseAi.carrierFighterRoom(ww2v3, british, List.of());

    ww2v3.performChange(
        ChangeFactory.addUnits(territory("1 Sea Zone", ww2v3), carrier(ww2v3).create(1, british)));
    ww2v3.performChange(
        ChangeFactory.addUnits(
            territory("United Kingdom", ww2v3), fighter(ww2v3).create(1, british)));

    assertThat(ProPurchaseAi.carrierFighterRoom(ww2v3, british, List.of())).isEqualTo(before + 3);
    assertThat(
            ProPurchaseAi.carrierFighterRoom(ww2v3, british, fighter(ww2v3).createTemp(2, british)))
        .isEqualTo(before + 1);
  }

  /// German battleships ring the United Kingdom and nobody can enter Eire, so Britain can reach the
  /// enemy only by sea, can't defend new ships and saves up for a fleet. It has 100 PUs, more than
  /// the United Kingdom's 8 slots can spend.
  private static GamePlayer purchaseForBritainBlockadedByGermanFleet(
      final boolean beta, final int carriers) {
    return purchaseForBritainBlockadedByGermanFleet(
        TestMapGameData.WW2V3_1941.getGameData(), beta, carriers);
  }

  private static GamePlayer purchaseForBritainBlockadedByGermanFleet(
      final GameData ww2v3, final boolean beta, final int carriers) {
    final GamePlayer british = british(ww2v3);
    for (final String seaZone :
        List.of("2 Sea Zone", "3 Sea Zone", "6 Sea Zone", "7 Sea Zone", "8 Sea Zone")) {
      ww2v3.performChange(
          ChangeFactory.addUnits(
              territory(seaZone, ww2v3), battleship(ww2v3).create(4, germans(ww2v3))));
    }
    ww2v3.performChange(
        ChangeFactory.addUnits(
            territory("1 Sea Zone", ww2v3), carrier(ww2v3).create(carriers, british)));
    purchaseForBritain(ww2v3, beta);
    return british;
  }

  private static void purchaseForBritain(final GameData ww2v3, final boolean beta) {
    purchaseForBritain(ww2v3, 100, beta);
  }

  private static void purchaseForBritain(
      final GameData ww2v3, final int pusToSpend, final boolean beta) {
    purchaseFor(british(ww2v3), "britishPurchase", pusToSpend, beta);
  }

  private static void purchaseFor(
      final GamePlayer player, final String step, final int pusToSpend, final boolean beta) {
    final GameData ww2v3 = player.getData();
    setPus(player, pusToSpend);
    final IDelegateBridge bridge = newDelegateBridge(player);
    advanceToStep(bridge, step);
    final PurchaseDelegate purchase = (PurchaseDelegate) ww2v3.getDelegate("purchase");
    purchase.setDelegateBridgeAndPlayer(bridge);
    final PlayerBridge playerBridge = Mockito.mock(PlayerBridge.class);
    when(playerBridge.getGameData()).thenReturn(ww2v3);
    ClientSetting.setPreferences(new MemoryPreferences());
    final ProAi ai = new ProAi("Test Name", "Test Player Label", beta);
    ai.initialize(playerBridge, player);

    try {
      ai.purchase(false, pusToSpend, purchase, ww2v3, player);
    } finally {
      ai.stopGame();
    }
  }

  /// The American battleships at Hawaii are two turns from Japan, so new ships there are safe.
  @Test
  void betaBuysWarshipsBeforeLandUnitsWhileAStrongerFleetCanReachItsIsland() {
    final GameData ww2v3 = japanWithAFactoryInManchuria();
    addTo(
        territory("53 Sea Zone", ww2v3),
        battleship(ww2v3).create(6, GameDataTestUtil.americans(ww2v3)));

    purchaseFor(japanese(ww2v3), "japanesePurchase", 40, true);

    assertThat(japanese(ww2v3).getUnits())
        .filteredOn(Matches.unitIsSea().and(Matches.unitIsNotSeaTransport()))
        .hasSizeGreaterThanOrEqualTo(2);
  }

  @Test
  void betaBuysLandUnitsWhenNoFleetCanReachItsIsland() {
    final GameData ww2v3 = japanWithAFactoryInManchuria();

    purchaseFor(japanese(ww2v3), "japanesePurchase", 40, true);

    assertThat(japanese(ww2v3).getUnits())
        .isNotEmpty()
        .noneMatch(Matches.unitIsSea().and(Matches.unitIsNotSeaTransport()));
  }

  @Test
  void stockHardDoesNotPutTheFleetFirst() {
    final GameData ww2v3 = japanWithAFactoryInManchuria();
    addTo(
        territory("53 Sea Zone", ww2v3),
        battleship(ww2v3).create(6, GameDataTestUtil.americans(ww2v3)));

    purchaseFor(japanese(ww2v3), "japanesePurchase", 40, false);

    assertThat(japanese(ww2v3).getUnits())
        .filteredOn(Matches.unitIsSea().and(Matches.unitIsNotSeaTransport()))
        .hasSizeLessThan(2);
  }

  /// Fifteen infantry already wait in Japan and there is no transport near. All 24 PUs would buy
  /// lift for six.
  @Test
  void betaBuysNoTroopsForAnIslandWhereTheyAreStranded() {
    final GameData ww2v3 = japanWithAFactoryInManchuria();
    final Territory manchuria = territory("Manchuria", ww2v3);
    removeFrom(manchuria, manchuria.getMatches(Matches.unitCanProduceUnits()));
    addTo(territory("Japan", ww2v3), infantry(ww2v3).create(15, japanese(ww2v3)));
    japanese(ww2v3)
        .setProductionFrontier(
            new ProductionFrontier(
                "infantry, transports and fighters",
                ww2v3,
                List.of(
                    ww2v3.getProductionRuleList().getProductionRule("buyTransport"),
                    ww2v3.getProductionRuleList().getProductionRule("buyInfantry"),
                    ww2v3.getProductionRuleList().getProductionRule("buyFighter"))));

    purchaseFor(japanese(ww2v3), "japanesePurchase", 24, true);

    assertThat(japanese(ww2v3).getUnits()).isNotEmpty().noneMatch(Matches.unitIsLand());
  }

  /// Six American battleships next to Japan would sink any ships it can buy this turn or next.
  @Test
  void betaBuysPlanesAgainstAFleetThatKeepsItsShipsOut() {
    final GameData ww2v3 = japanWithStrandedTroopsNextTo("battleship", 6);

    purchaseFor(japanese(ww2v3), "japanesePurchase", 24, true);

    assertThat(japanese(ww2v3).getUnits()).hasSize(2).allMatch(Matches.unitIsAir());
  }

  /// One cruiser sinks what 10 PUs buy, but not the battleship that next turn's income adds up to.
  @Test
  void betaSavesUpForShipsThatHoldNextTurn() {
    final GameData ww2v3 = japanWithStrandedTroopsNextTo("cruiser", 1);

    purchaseFor(japanese(ww2v3), "japanesePurchase", 10, true);

    assertThat(japanese(ww2v3).getUnits()).isEmpty();
  }

  private static GameData japanWithStrandedTroopsNextTo(final String warship, final int count) {
    final GameData ww2v3 = japanWithAFactoryInManchuria();
    final Territory manchuria = territory("Manchuria", ww2v3);
    removeFrom(manchuria, manchuria.getMatches(Matches.unitCanProduceUnits()));
    addTo(territory("Japan", ww2v3), infantry(ww2v3).create(20, japanese(ww2v3)));
    addTo(
        territory("61 Sea Zone", ww2v3),
        ww2v3
            .getUnitTypeList()
            .getUnitTypeOrThrow(warship)
            .create(count, GameDataTestUtil.americans(ww2v3)));
    return ww2v3;
  }

  /// The factory in Manchuria could use all 14 PUs, but six more infantry already wait in Japan
  /// with no transport near.
  @Test
  void betaBuysTransportsForWaitingTroopsBeforeMoreLandUnits() {
    final GameData ww2v3 = japanWithAFactoryInManchuria();
    // Nobody is left to attack Manchuria, so it needs no garrison
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getMatches(Matches.enemyUnit(japanese(ww2v3))));
    }
    addTo(territory("Japan", ww2v3), infantry(ww2v3).create(6, japanese(ww2v3)));

    purchaseFor(japanese(ww2v3), "japanesePurchase", 14, true);

    assertThat(japanese(ww2v3).getUnits()).anyMatch(Matches.unitIsSeaTransport());
  }

  /// Manchuria needs a garrison against the Chinese, but six more infantry already wait in Japan
  /// with no transport near.
  @Test
  void betaBuysTransportsForWaitingTroopsBeforeGarrisons() {
    final GameData ww2v3 = japanWithAFactoryInManchuria();
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getMatches(Matches.enemyUnit(japanese(ww2v3))));
    }
    addTo(
        ww2v3
            .getMap()
            .getNeighbors(territory("Manchuria", ww2v3), Matches.isTerritoryOwnedBy(chinese(ww2v3)))
            .stream()
            .findFirst()
            .orElseThrow(),
        infantry(ww2v3).create(8, chinese(ww2v3)));
    addTo(territory("Japan", ww2v3), infantry(ww2v3).create(6, japanese(ww2v3)));

    purchaseFor(japanese(ww2v3), "japanesePurchase", 14, true);

    assertThat(japanese(ww2v3).getUnits()).anyMatch(Matches.unitIsSeaTransport());
  }

  /// Japan's infantry has no transport near, but eight American tanks can land next turn.
  @Test
  void betaDefendsItsCapitalAgainstALandingBeforeItBuysTransports() {
    final GameData ww2v3 = japanWithAFactoryInManchuria();
    final GamePlayer americans = GameDataTestUtil.americans(ww2v3);
    final Territory japan = territory("Japan", ww2v3);
    removeFrom(japan, japan.getMatches(Matches.unitCanProduceUnits().negate()));
    addTo(japan, infantry(ww2v3).create(4, japanese(ww2v3)));
    final Territory coast =
        ww2v3.getMap().getNeighbors(japan, Matches.territoryIsWater()).iterator().next();
    for (int i = 0; i < 8; i++) {
      final Unit transport = GameDataTestUtil.transport(ww2v3).create(americans);
      final Unit tank = armour(ww2v3).create(americans);
      tank.setTransportedBy(transport);
      addTo(coast, List.of(transport, tank));
    }

    purchaseFor(japanese(ww2v3), "japanesePurchase", 24, true);

    assertThat(japanese(ww2v3).getMatches(Matches.unitIsLand())).hasSizeGreaterThanOrEqualTo(5);
  }

  /// Manchuria needs a garrison against the Chinese, but the American battleships are the race that
  /// Japan can't lose.
  @Test
  void betaBuysItsFleetBeforeGarrisons() {
    final GameData ww2v3 = japanWithAFactoryInManchuria();
    final Territory manchuria = territory("Manchuria", ww2v3);
    addTo(
        ww2v3.getMap().getNeighbors(manchuria, Matches.isTerritoryOwnedBy(chinese(ww2v3))).stream()
            .findFirst()
            .orElseThrow(),
        infantry(ww2v3).create(8, chinese(ww2v3)));
    addTo(
        territory("53 Sea Zone", ww2v3),
        battleship(ww2v3).create(6, GameDataTestUtil.americans(ww2v3)));

    purchaseFor(japanese(ww2v3), "japanesePurchase", 24, true);

    assertThat(japanese(ww2v3).getUnits())
        .filteredOn(Matches.unitIsLand())
        .hasSizeLessThanOrEqualTo(1);
  }

  /// No other ships or planes are on the map. Chinese infantry stands next to Manchuria.
  private static GameData japanWithAFactoryInManchuria() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getMatches(t.isWater() ? unit -> true : Matches.unitIsAir()));
    }
    final Territory manchuria = territory("Manchuria", ww2v3);
    addTo(manchuria, factory(ww2v3).create(1, japanese(ww2v3)));
    return ww2v3;
  }

  /// No ships are left at sea, so a single German bomber is all that threatens a new British fleet.
  @Test
  void betaBuysAFleetWhereOnlyPlanesThreatenAnEmptySeaZone() {
    final GameData ww2v3 = britainFacingOneGermanBomber();

    purchaseForBritain(ww2v3, true);

    assertThat(british(ww2v3).getUnits())
        .anyMatch(Matches.unitIsSea().and(Matches.unitIsNotSeaTransport()));
  }

  /// A submarine dives when the bomber comes, so new transports next to it would be alone.
  @Test
  void betaBuysAnEscortForTransportsThatOnlyASubmarineGuards() {
    final GameData ww2v3 = britainFacingOneGermanBomber();
    addNextToBritain(ww2v3, GameDataTestUtil.submarine(ww2v3));

    purchaseForBritain(ww2v3, true);

    assertThat(british(ww2v3).getUnits()).anyMatch(IS_SURFACE_WARSHIP);
  }

  /// The battleship beats the bomber, so Britain can spend everything on transports and troops.
  @Test
  void betaBuysNoEscortForTransportsThatABattleshipGuards() {
    final GameData ww2v3 = britainFacingOneGermanBomber();
    addNextToBritain(ww2v3, battleship(ww2v3));

    purchaseForBritain(ww2v3, true);

    assertThat(british(ww2v3).getUnits()).isNotEmpty().noneMatch(IS_SURFACE_WARSHIP);
  }

  private static final Predicate<Unit> IS_SURFACE_WARSHIP =
      Matches.unitIsSea().and(Matches.unitIsNotSeaTransport()).and(Matches.unitCanEvade().negate());

  private static void addNextToBritain(final GameData ww2v3, final UnitType ship) {
    ww2v3
        .getMap()
        .getNeighbors(territory("United Kingdom", ww2v3), Matches.territoryIsWater())
        .forEach(zone -> addTo(zone, ship.create(1, british(ww2v3))));
  }

  /// No ships are left at sea, so a single German bomber is all that threatens a new British fleet.
  private static GameData britainFacingOneGermanBomber() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getMatches(t.isWater() ? unit -> true : Matches.unitIsAir()));
    }
    ww2v3.performChange(
        ChangeFactory.addUnits(
            territory("Northwestern Europe", ww2v3),
            GameDataTestUtil.bomber(ww2v3).create(1, germans(ww2v3))));
    return ww2v3;
  }

  /// A transport has room for one tank, and infantry can't be shipped here.
  @Test
  void transportsGetOnlyCargoThatFits() throws Exception {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer british = british(ww2v3);
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getMatches(Matches.unitCanProduceUnits().negate()));
    }
    final ProductionRuleList rules = ww2v3.getProductionRuleList();
    british.setProductionFrontier(
        new ProductionFrontier(
            "infantry, tanks, transports and destroyers",
            ww2v3,
            List.of(
                rules.getProductionRule("buyInfantry"),
                rules.getProductionRule("buyArmour"),
                rules.getProductionRule("buyTransport"),
                rules.getProductionRule("buyDestroyer"))));
    infantry(ww2v3).getUnitAttachment().getPropertyOrThrow("transportCost").setValue(-1);

    purchaseForBritain(ww2v3, false);

    final int transports = british.getMatches(Matches.unitIsSeaTransport()).size();
    assertThat(british.getMatches(Matches.unitIsLand()))
        .isNotEmpty()
        .hasSizeLessThanOrEqualTo(transports)
        .allMatch(Matches.unitIsOfType(armour(ww2v3)));
  }

  /// A transport has room for 5. Infantry either can't be shipped or takes up too much room.
  @ParameterizedTest
  @ValueSource(ints = {-1, 6})
  void noTransportsAreBoughtWhenNothingCanBoardThem(final int infantryTransportCost)
      throws Exception {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer british = british(ww2v3);
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getMatches(Matches.unitCanProduceUnits().negate()));
    }
    final ProductionRuleList rules = ww2v3.getProductionRuleList();
    british.setProductionFrontier(
        new ProductionFrontier(
            "infantry, transports and destroyers",
            ww2v3,
            List.of(
                rules.getProductionRule("buyInfantry"),
                rules.getProductionRule("buyTransport"),
                rules.getProductionRule("buyDestroyer"))));
    infantry(ww2v3)
        .getUnitAttachment()
        .getPropertyOrThrow("transportCost")
        .setValue(infantryTransportCost);

    purchaseForBritain(ww2v3, false);

    assertThat(british.getMatches(Matches.unitIsLand())).isNotEmpty();
    assertThat(british.getMatches(Matches.unitIsSeaTransport())).isEmpty();
  }

  /// Britain may own a single infantry, so once it is bought nothing is left to fill a transport.
  @Test
  void noTransportsAreBoughtOnceTheirCargoReachesItsBuildLimit() throws Exception {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer british = british(ww2v3);
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getMatches(Matches.unitCanProduceUnits().negate()));
    }
    final ProductionRuleList rules = ww2v3.getProductionRuleList();
    british.setProductionFrontier(
        new ProductionFrontier(
            "infantry, transports and destroyers",
            ww2v3,
            List.of(
                rules.getProductionRule("buyInfantry"),
                rules.getProductionRule("buyTransport"),
                rules.getProductionRule("buyDestroyer"))));
    infantry(ww2v3).getUnitAttachment().getPropertyOrThrow("maxBuiltPerPlayer").setValue(1);

    purchaseForBritain(ww2v3, false);

    assertThat(british.getMatches(Matches.unitIsLand())).hasSize(1);
    assertThat(british.getMatches(Matches.unitIsSeaTransport())).hasSizeLessThanOrEqualTo(1);
  }

  /// Britain fills its slots with transports and infantry, and has PUs left to swap infantry for
  /// tanks, which can't be shipped here.
  @Test
  void upgradesKeepCargoThatCanBeShipped() throws Exception {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer british = british(ww2v3);
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getMatches(Matches.unitCanProduceUnits().negate()));
    }
    final ProductionRuleList rules = ww2v3.getProductionRuleList();
    british.setProductionFrontier(
        new ProductionFrontier(
            "infantry, tanks, transports and destroyers",
            ww2v3,
            List.of(
                rules.getProductionRule("buyInfantry"),
                rules.getProductionRule("buyArmour"),
                rules.getProductionRule("buyTransport"),
                rules.getProductionRule("buyDestroyer"))));
    armour(ww2v3).getUnitAttachment().getPropertyOrThrow("transportCost").setValue(-1);

    purchaseForBritain(ww2v3, false);

    assertThat(british.getMatches(Matches.unitIsLand()))
        .isNotEmpty()
        .allMatch(Matches.unitIsOfType(infantry(ww2v3)));
  }

  private void setupShouldSaveUpForAFleetTest() {
    setupShouldSaveUpForAFleetTest(new ProAi("Test Name", "Test Player Label"));
  }

  private void setupShouldSaveUpForAFleetTest(final ProAi ai) {
    proAi = ai;
    gameData = TestMapGameData.VICTORY_TEST_SHOULD_SAVE_UP_FOR_A_FLEET.getGameData();
    gamePlayer = gameData.getPlayerList().getPlayerId("Italians");
    final IDelegateBridge testBridge = newDelegateBridge(gamePlayer);
    purchaseDelegate = (PurchaseDelegate) gameData.getDelegate("purchase");
    final PlayerBridge playerBridgeMock = Mockito.mock(PlayerBridge.class);

    purchaseDelegate.setDelegateBridgeAndPlayer(testBridge);
    proAi.initialize(playerBridgeMock, gamePlayer);
    ClientSetting.setPreferences(new MemoryPreferences());

    when(playerBridgeMock.getGameData()).thenReturn(gameData);
  }
}
