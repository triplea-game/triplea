package games.strategy.triplea.ai.pro.simulate;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.bomber;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.destroyer;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.submarine;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.triplea.Constants;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.data.ProBattleResult;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.delegate.battle.BattleTracker;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ProSimulateTurnUtilsTest {
  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final BattleTracker battleTracker = gameData.getBattleDelegate().getBattleTracker();
  private final ProOddsCalculator calc = mock(ProOddsCalculator.class);

  @Test
  void bombingRaidLeavesTargetWithItsOwner() {
    final GamePlayer british = british(gameData);
    final Territory unitedKingdom = gameData.getMap().getTerritoryOrThrow("United Kingdom");
    final Territory germany = gameData.getMap().getTerritoryOrThrow("Germany");
    final List<Unit> bombers = bomber(gameData).create(1, british);
    addTo(germany, bombers);
    final IDelegateBridge bridge = newDelegateBridge(british);
    battleTracker.addBattle(
        gameData.getMap().getRouteOrElseThrow(unitedKingdom, germany, it -> true),
        bombers,
        true,
        british,
        bridge,
        null,
        List.of(),
        Map.of(),
        false);
    when(calc.callBattleCalc(any(), any(), any(), any(), any()))
        .thenReturn(new ProBattleResult(100, 10, false, bombers, List.of(), 1));

    ProSimulateTurnUtils.simulateBattles(new ProData(), gameData, british, bridge, calc, Map.of());

    assertThat(germany.getOwner()).isEqualTo(germans(gameData));
    assertThat(battleTracker.wasConquered(germany)).isFalse();
  }

  @Test
  void landBattleWonWithOnlyAirLeftLeavesTerritoryWithItsOwner() {
    final GamePlayer russians = russians(gameData);
    final Territory karelia = gameData.getMap().getTerritoryOrThrow("Karelia S.S.R.");
    final Territory belorussia = gameData.getMap().getTerritoryOrThrow("Belorussia");
    final List<Unit> fighters = fighter(gameData).create(1, russians);
    final List<Unit> infantry = infantry(gameData).create(1, russians);
    final List<Unit> attackers = List.of(fighters.get(0), infantry.get(0));
    addTo(belorussia, attackers);
    final IDelegateBridge bridge = newDelegateBridge(russians);
    battleTracker.addBattle(
        gameData.getMap().getRouteOrElseThrow(karelia, belorussia, it -> true),
        attackers,
        russians,
        bridge,
        null,
        List.of());
    when(calc.callBattleCalc(any(), any(), any(), any(), any()))
        .thenReturn(new ProBattleResult(100, 10, false, fighters, List.of(), 2));

    ProSimulateTurnUtils.simulateBattles(new ProData(), gameData, russians, bridge, calc, Map.of());

    assertThat(belorussia.getOwner()).isEqualTo(germans(gameData));
    assertThat(battleTracker.wasConquered(belorussia)).isFalse();
  }

  @Test
  void undefendedLandingWaitingOnSeaBattleTakesTerritory() {
    final GamePlayer british = british(gameData);
    final Territory seaZone12 = gameData.getMap().getTerritoryOrThrow("12 Sea Zone");
    final Territory seaZone13 = gameData.getMap().getTerritoryOrThrow("13 Sea Zone");
    final Territory algeria = gameData.getMap().getTerritoryOrThrow("Algeria");
    removeFrom(algeria, List.copyOf(algeria.getUnits()));
    addTo(seaZone12, submarine(gameData).create(1, germans(gameData)));
    final List<Unit> destroyers = destroyer(gameData).create(1, british);
    addTo(seaZone12, destroyers);
    final List<Unit> infantry = infantry(gameData).create(1, british);
    addTo(algeria, infantry);
    final IDelegateBridge bridge = newDelegateBridge(british);
    battleTracker.addBattle(
        gameData.getMap().getRouteOrElseThrow(seaZone13, seaZone12, it -> true),
        destroyers,
        british,
        bridge,
        null,
        List.of());
    battleTracker.addBattle(
        gameData.getMap().getRouteOrElseThrow(seaZone12, algeria, it -> true),
        infantry,
        british,
        bridge,
        null,
        List.of());
    when(calc.callBattleCalc(any(), any(), any(), any(), any())).thenReturn(new ProBattleResult());

    ProSimulateTurnUtils.simulateBattles(new ProData(), gameData, british, bridge, calc, Map.of());

    assertThat(algeria.getOwner()).isEqualTo(british);
    assertThat(battleTracker.wasConquered(algeria)).isTrue();
  }

  @Test
  void undefendedLandingKeepsItsAttackers() {
    final GamePlayer british = british(gameData);
    final Territory seaZone12 = gameData.getMap().getTerritoryOrThrow("12 Sea Zone");
    final Territory seaZone13 = gameData.getMap().getTerritoryOrThrow("13 Sea Zone");
    final Territory algeria = gameData.getMap().getTerritoryOrThrow("Algeria");
    removeFrom(algeria, List.copyOf(algeria.getUnits()));
    addTo(seaZone12, submarine(gameData).create(1, germans(gameData)));
    final List<Unit> destroyers = destroyer(gameData).create(1, british);
    addTo(seaZone12, destroyers);
    final List<Unit> infantry = infantry(gameData).create(1, british);
    addTo(algeria, infantry);
    final IDelegateBridge bridge = newDelegateBridge(british);
    battleTracker.addBattle(
        gameData.getMap().getRouteOrElseThrow(seaZone13, seaZone12, it -> true),
        destroyers,
        british,
        bridge,
        null,
        List.of());
    battleTracker.addBattle(
        gameData.getMap().getRouteOrElseThrow(seaZone12, algeria, it -> true),
        infantry,
        british,
        bridge,
        null,
        List.of());
    when(calc.callBattleCalc(any(), any(), any(), any(), any())).thenReturn(new ProBattleResult());

    ProSimulateTurnUtils.simulateBattles(new ProData(), gameData, british, bridge, calc, Map.of());

    assertThat(algeria.getUnits()).containsExactlyElementsOf(infantry);
  }

  @Test
  void landBattleWonWithLandUnitLeftTakesTerritory() {
    final GamePlayer russians = russians(gameData);
    final Territory karelia = gameData.getMap().getTerritoryOrThrow("Karelia S.S.R.");
    final Territory belorussia = gameData.getMap().getTerritoryOrThrow("Belorussia");
    final List<Unit> fighters = fighter(gameData).create(1, russians);
    final List<Unit> infantry = infantry(gameData).create(1, russians);
    final List<Unit> attackers = List.of(fighters.get(0), infantry.get(0));
    addTo(belorussia, attackers);
    final IDelegateBridge bridge = newDelegateBridge(russians);
    battleTracker.addBattle(
        gameData.getMap().getRouteOrElseThrow(karelia, belorussia, it -> true),
        attackers,
        russians,
        bridge,
        null,
        List.of());
    when(calc.callBattleCalc(any(), any(), any(), any(), any()))
        .thenReturn(new ProBattleResult(100, 10, true, attackers, List.of(), 2));

    ProSimulateTurnUtils.simulateBattles(new ProData(), gameData, russians, bridge, calc, Map.of());

    assertThat(belorussia.getOwner()).isEqualTo(russians);
    assertThat(battleTracker.wasConquered(belorussia)).isTrue();
  }

  @Test
  void strafeThatDoesNotWinRetreatsAndLeavesItsAirToLand() {
    final GamePlayer russians = russians(gameData);
    final Territory karelia = gameData.getMap().getTerritoryOrThrow("Karelia S.S.R.");
    final Territory belorussia = gameData.getMap().getTerritoryOrThrow("Belorussia");
    final List<Unit> fighters = fighter(gameData).create(1, russians);
    final List<Unit> infantry = infantry(gameData).create(2, russians);
    final List<Unit> defenders = List.copyOf(belorussia.getUnits());
    final IDelegateBridge bridge = attackBelorussia(karelia, fighters, infantry);
    final List<Unit> survivors = List.of(fighters.getFirst(), infantry.getFirst());
    when(calc.callBattleCalcRetreatAfterRound(any(), any(), any(), any(), any(), eq(1)))
        .thenReturn(new ProBattleResult(0, 3, true, survivors, List.of(defenders.getLast()), 1));
    when(calc.callBattleCalc(any(), any(), any(), any(), any()))
        .thenReturn(new ProBattleResult(100, 5, true, survivors, List.of(), 3));

    ProSimulateTurnUtils.simulateBattles(
        new ProData(), gameData, russians, bridge, calc, Map.of("Belorussia", 1));

    assertThat(belorussia.getOwner()).isEqualTo(germans(gameData));
    assertThat(battleTracker.wasConquered(belorussia)).isFalse();
    assertThat(belorussia.getUnits())
        .containsExactlyInAnyOrder(defenders.getLast(), fighters.getFirst());
    assertThat(karelia.getUnits()).contains(infantry.getFirst()).doesNotContain(infantry.getLast());
  }

  @Test
  void strafeThatWinsOutrightTakesTerritory() {
    final GamePlayer russians = russians(gameData);
    final Territory karelia = gameData.getMap().getTerritoryOrThrow("Karelia S.S.R.");
    final Territory belorussia = gameData.getMap().getTerritoryOrThrow("Belorussia");
    final List<Unit> infantry = infantry(gameData).create(2, russians);
    final IDelegateBridge bridge = attackBelorussia(karelia, List.of(), infantry);
    when(calc.callBattleCalcRetreatAfterRound(any(), any(), any(), any(), any(), eq(1)))
        .thenReturn(new ProBattleResult(100, 9, true, infantry, List.of(), 1));

    ProSimulateTurnUtils.simulateBattles(
        new ProData(), gameData, russians, bridge, calc, Map.of("Belorussia", 1));

    assertThat(belorussia.getOwner()).isEqualTo(russians);
    assertThat(belorussia.getUnits()).containsExactlyInAnyOrderElementsOf(infantry);
  }

  @Test
  void anAllysCargoStaysAfloatWithItsTransportAndSinksWithIt() {
    // WW2V2 rules leave an ally's units out of the battle
    gameData.getProperties().set(Constants.WW2V2, false);
    final GamePlayer british = british(gameData);
    final Territory seaZone12 = gameData.getMap().getTerritoryOrThrow("12 Sea Zone");
    final Territory seaZone13 = gameData.getMap().getTerritoryOrThrow("13 Sea Zone");
    addTo(seaZone12, submarine(gameData).create(1, germans(gameData)));
    final Unit survivingTransport = transport(gameData).create(1, british).getFirst();
    final Unit sunkTransport = transport(gameData).create(1, british).getFirst();
    final Unit survivingCargo = infantry(gameData).create(1, russians(gameData)).getFirst();
    final Unit sunkCargo = infantry(gameData).create(1, russians(gameData)).getFirst();
    survivingCargo.setTransportedBy(survivingTransport);
    sunkCargo.setTransportedBy(sunkTransport);
    final List<Unit> attackers =
        List.of(survivingTransport, survivingCargo, sunkTransport, sunkCargo);
    addTo(seaZone12, attackers);
    final IDelegateBridge bridge = newDelegateBridge(british);
    battleTracker.addBattle(
        gameData.getMap().getRouteOrElseThrow(seaZone13, seaZone12, it -> true),
        attackers,
        british,
        bridge,
        null,
        List.of());
    when(calc.callBattleCalc(any(), any(), any(), any(), any()))
        .thenReturn(new ProBattleResult(100, 0, true, List.of(survivingTransport), List.of(), 1));

    ProSimulateTurnUtils.simulateBattles(new ProData(), gameData, british, bridge, calc, Map.of());

    assertThat(seaZone12.getUnits()).containsExactlyInAnyOrder(survivingTransport, survivingCargo);
  }

  private IDelegateBridge attackBelorussia(
      final Territory from, final List<Unit> fighters, final List<Unit> infantry) {
    final GamePlayer russians = russians(gameData);
    final Territory belorussia = gameData.getMap().getTerritoryOrThrow("Belorussia");
    final List<Unit> attackers = new ArrayList<>(fighters);
    attackers.addAll(infantry);
    addTo(belorussia, attackers);
    final IDelegateBridge bridge = newDelegateBridge(russians);
    battleTracker.addBattle(
        gameData.getMap().getRouteOrElseThrow(from, belorussia, it -> true),
        attackers,
        russians,
        bridge,
        null,
        List.of());
    return bridge;
  }
}
