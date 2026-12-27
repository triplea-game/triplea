package games.strategy.triplea.ai.pro.util;

import static games.strategy.triplea.delegate.GameDataTestUtil.aaGun;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.italians;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.Constants;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.data.ProBattleResult;
import games.strategy.triplea.odds.calculator.AggregateResults;
import games.strategy.triplea.odds.calculator.BattleCalculatorFactory;
import games.strategy.triplea.odds.calculator.IBattleCalculator;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

class ProOddsCalculatorTest extends AbstractClientSettingTestCase {
  private final GameData gameData = TestMapGameData.REVISED.getGameData();

  @Test
  void retreatAfterRoundIsSetForTheSimulationThenCleared() {
    final IBattleCalculator battleCalculator = mock(IBattleCalculator.class);
    when(battleCalculator.calculate(
            any(), any(), any(), any(), any(), any(), any(), anyBoolean(), anyInt()))
        .thenReturn(mock(AggregateResults.class));
    final Territory karelia = territory("Karelia S.S.R.", gameData);
    final List<Unit> attackers = infantry(gameData).create(2, germans(gameData));
    final List<Unit> defenders = infantry(gameData).create(1, russians(gameData));

    new ProOddsCalculator(battleCalculator)
        .callBattleCalcRetreatAfterRound(
            new ProData(), karelia, attackers, defenders, List.of(), 2);

    final InOrder inOrder = inOrder(battleCalculator);
    inOrder.verify(battleCalculator).setRetreatAfterRound(2);
    inOrder
        .verify(battleCalculator)
        .calculate(any(), any(), any(), any(), any(), any(), any(), anyBoolean(), anyInt());
    inOrder.verify(battleCalculator).setRetreatAfterRound(-1);
  }

  @Test
  void interceptorsKilledInTheAirBattleAreNotInTheMainBattle() {
    final GameData airData = TestMapGameData.AIR_BATTLE.getGameData();
    final IBattleCalculator battleCalculator = mockCalculator();
    final Territory site = territory("red middle 1", airData);
    final List<Unit> escorts = fighter(airData).create(100, italians(airData));
    final List<Unit> interceptor = fighter(airData).create(1, russians(airData));
    final List<Unit> infantry = infantry(airData).create(1, russians(airData));
    final List<Unit> defenders = new ArrayList<>(interceptor);
    defenders.addAll(infantry);

    new ProOddsCalculator(battleCalculator)
        .callBattleCalc(new ProData(), site, escorts, defenders, List.of());

    final ArgumentCaptor<Collection<Unit>> attacking = ArgumentCaptor.captor();
    final ArgumentCaptor<Collection<Unit>> defending = ArgumentCaptor.captor();
    verify(battleCalculator)
        .calculate(
            any(),
            any(),
            any(),
            attacking.capture(),
            defending.capture(),
            any(),
            any(),
            anyBoolean(),
            anyInt());
    assertThat(defending.getValue()).containsExactlyElementsOf(infantry);
    assertThat(attacking.getValue()).containsExactlyInAnyOrderElementsOf(escorts);
  }

  @Test
  void mainBattleKeepsEveryUnitWhenAirBattlesAreOff() {
    final GameData airData = TestMapGameData.AIR_BATTLE.getGameData();
    airData.getProperties().set(Constants.BATTLES_MAY_BE_PRECEEDED_BY_AIR_BATTLES, false);
    final IBattleCalculator battleCalculator = mockCalculator();
    final Territory site = territory("red middle 1", airData);
    final List<Unit> escorts = fighter(airData).create(100, italians(airData));
    final List<Unit> defenders = fighter(airData).create(1, russians(airData));

    new ProOddsCalculator(battleCalculator)
        .callBattleCalc(new ProData(), site, escorts, defenders, List.of());

    final ArgumentCaptor<Collection<Unit>> defending = ArgumentCaptor.captor();
    verify(battleCalculator)
        .calculate(
            any(), any(), any(), any(), defending.capture(), any(), any(), anyBoolean(), anyInt());
    assertThat(defending.getValue()).containsExactlyElementsOf(defenders);
  }

  @Test
  void infrastructureOnlyDefendersStillGoToTheCalculatorWhenThereIsNoAirBattle() {
    final IBattleCalculator battleCalculator = mockCalculator();
    final Territory karelia = territory("Karelia S.S.R.", gameData);
    final List<Unit> attackers = infantry(gameData).create(2, germans(gameData));
    final List<Unit> defenders = aaGun(gameData).create(1, russians(gameData));

    new ProOddsCalculator(battleCalculator)
        .callBattleCalc(new ProData(), karelia, attackers, defenders, List.of());

    verify(battleCalculator)
        .calculate(any(), any(), any(), any(), any(), any(), any(), anyBoolean(), anyInt());
  }

  @Test
  void escortsWipedOutInTheAirBattleLoseWithoutAMainBattle() {
    final GameData airData = TestMapGameData.AIR_BATTLE.getGameData();
    final IBattleCalculator battleCalculator = mockCalculator();
    final Territory site = territory("red middle 1", airData);
    final List<Unit> escorts = fighter(airData).create(1, italians(airData));
    final List<Unit> defenders = fighter(airData).create(100, russians(airData));

    final ProBattleResult result =
        new ProOddsCalculator(battleCalculator)
            .callBattleCalc(new ProData(), site, escorts, defenders, List.of());

    verify(battleCalculator, never())
        .calculate(any(), any(), any(), any(), any(), any(), any(), anyBoolean(), anyInt());
    assertThat(result.getWinPercentage()).isEqualTo(0);
    assertThat(result.getAverageAttackersRemaining()).isEmpty();
  }

  @Test
  void aRepeatedBattleIsSimulatedOnce() {
    final IBattleCalculator battleCalculator = mockCalculator();
    final ProOddsCalculator calc = new ProOddsCalculator(battleCalculator);
    final ProData proData = new ProData();
    final Territory karelia = territory("Karelia S.S.R.", gameData);
    final List<Unit> attackers = infantry(gameData).create(2, germans(gameData));
    final List<Unit> defenders = infantry(gameData).create(1, russians(gameData));

    final ProBattleResult first =
        calc.callBattleCalc(proData, karelia, attackers, defenders, List.of());
    final ProBattleResult second =
        calc.callBattleCalc(proData, karelia, attackers, defenders, List.of());

    assertThat(second).isSameAs(first);
    verifySimulations(battleCalculator, 1);
  }

  @Test
  void aBattleWithADamagedUnitIsNotARepeat() {
    final IBattleCalculator battleCalculator = mockCalculator();
    final ProOddsCalculator calc = new ProOddsCalculator(battleCalculator);
    final ProData proData = new ProData();
    final Territory karelia = territory("Karelia S.S.R.", gameData);
    final List<Unit> attackers = infantry(gameData).create(2, germans(gameData));
    final List<Unit> defenders = infantry(gameData).create(1, russians(gameData));

    calc.callBattleCalc(proData, karelia, attackers, defenders, List.of());
    attackers.get(0).setHits(1);
    calc.callBattleCalc(proData, karelia, attackers, defenders, List.of());

    verifySimulations(battleCalculator, 2);
  }

  @Test
  void aStrafeIsNotARepeatOfTheFullBattle() {
    final IBattleCalculator battleCalculator = mockCalculator();
    final ProOddsCalculator calc = new ProOddsCalculator(battleCalculator);
    final ProData proData = new ProData();
    final Territory karelia = territory("Karelia S.S.R.", gameData);
    final List<Unit> attackers = infantry(gameData).create(2, germans(gameData));
    final List<Unit> defenders = infantry(gameData).create(1, russians(gameData));

    calc.callBattleCalc(proData, karelia, attackers, defenders, List.of());
    calc.callBattleCalcRetreatAfterRound(proData, karelia, attackers, defenders, List.of(), 2);

    verifySimulations(battleCalculator, 2);
  }

  @Test
  void initializingTheDataForgetsEarlierBattles() {
    final IBattleCalculator battleCalculator = mockCalculator();
    final ProOddsCalculator calc = new ProOddsCalculator(battleCalculator);
    final ProData proData = new ProData();
    final Territory karelia = territory("Karelia S.S.R.", gameData);
    final List<Unit> attackers = infantry(gameData).create(2, germans(gameData));
    final List<Unit> defenders = infantry(gameData).create(1, russians(gameData));

    calc.callBattleCalc(proData, karelia, attackers, defenders, List.of());
    proData.initializeSimulation(null, gameData, germans(gameData));
    calc.callBattleCalc(proData, karelia, attackers, defenders, List.of());

    verifySimulations(battleCalculator, 2);
  }

  private static void verifySimulations(final IBattleCalculator battleCalculator, final int times) {
    verify(battleCalculator, times(times))
        .calculate(any(), any(), any(), any(), any(), any(), any(), anyBoolean(), anyInt());
  }

  @Test
  void hardBetaCountsOnlyWinsThatKeepLandUnitWithBoundedContextCalculator() {
    ClientSetting.useBoundedContextBattleCalc.setValue(true);
    final IBattleCalculator battleCalculator = BattleCalculatorFactory.newBattleCalculator();
    battleCalculator.setGameData(gameData);
    final Territory karelia = territory("Karelia S.S.R.", gameData);
    // The lone infantry is the first casualty, so nearly every win leaves only fighters
    final List<Unit> attackers = new ArrayList<>(infantry(gameData).create(1, germans(gameData)));
    attackers.addAll(fighter(gameData).create(10, germans(gameData)));
    final List<Unit> defenders = infantry(gameData).create(5, russians(gameData));

    final ProBattleResult result =
        new ProOddsCalculator(battleCalculator)
            .callBattleCalc(new ProData(true), karelia, attackers, defenders, List.of());

    assertThat(result.getWinPercentage()).isGreaterThan(90);
    assertThat(result.getCapturePercentage()).isLessThan(50);
  }

  @ParameterizedTest
  @CsvSource({"true, false", "true, true", "false, false", "false, true"})
  void aFailedAttackGainsNothingFromCargoThatStaysAfloat(
      final boolean loaded, final boolean useBeta) {
    ClientSetting.useBoundedContextBattleCalc.setValue(useBeta);
    fighter(gameData).getUnitAttachment().setAttack(0);
    transport(gameData).getUnitAttachment().setDefense(6);
    final IBattleCalculator battleCalculator = BattleCalculatorFactory.newBattleCalculator();
    battleCalculator.setGameData(gameData);
    final List<Unit> defenders = transport(gameData).create(1, russians(gameData));
    final List<Unit> cargo = infantry(gameData).create(2, russians(gameData));
    if (loaded) {
      cargo.forEach(unit -> unit.setTransportedBy(defenders.getFirst()));
    }
    defenders.addAll(cargo);

    final ProBattleResult result =
        new ProOddsCalculator(battleCalculator)
            .callBattleCalc(
                new ProData(),
                territory("4 Sea Zone", gameData),
                fighter(gameData).create(1, germans(gameData)),
                defenders,
                List.of());

    assertThat(result.getWinPercentage()).isZero();
    assertThat(result.getTuvSwing()).isEqualTo(-10);
  }

  @ParameterizedTest
  @CsvSource({"Germans, false", "Germans, true", "Japanese, false", "Japanese, true"})
  void aSafeWinCountsTheAttackersCargoAsNeitherGainNorLoss(
      final String cargoOwner, final boolean useBeta) {
    ClientSetting.useBoundedContextBattleCalc.setValue(useBeta);
    fighter(gameData).getUnitAttachment().setAttack(6);
    transport(gameData).getUnitAttachment().setDefense(0);
    final IBattleCalculator battleCalculator = BattleCalculatorFactory.newBattleCalculator();
    battleCalculator.setGameData(gameData);
    final List<Unit> attackers = transport(gameData).create(1, germans(gameData));
    final List<Unit> cargo =
        infantry(gameData).create(2, gameData.getPlayerList().getPlayerId(cargoOwner));
    cargo.forEach(unit -> unit.setTransportedBy(attackers.getFirst()));
    attackers.addAll(cargo);
    attackers.addAll(fighter(gameData).create(1, germans(gameData)));

    final ProBattleResult result =
        new ProOddsCalculator(battleCalculator)
            .callBattleCalc(
                new ProData(),
                territory("4 Sea Zone", gameData),
                attackers,
                transport(gameData).create(1, russians(gameData)),
                List.of());

    assertThat(result.getWinPercentage()).isEqualTo(100);
    assertThat(result.getTuvSwing()).isEqualTo(8);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void anAllysCargoListedFirstIsNotTakenForTheAttacker(final boolean useBeta) {
    ClientSetting.useBoundedContextBattleCalc.setValue(useBeta);
    fighter(gameData).getUnitAttachment().setAttack(6);
    transport(gameData).getUnitAttachment().setDefense(0);
    final IBattleCalculator battleCalculator = BattleCalculatorFactory.newBattleCalculator();
    battleCalculator.setGameData(gameData);
    final Unit transport = transport(gameData).create(1, germans(gameData)).getFirst();
    final Unit alliedCargo =
        infantry(gameData).create(1, gameData.getPlayerList().getPlayerId("Japanese")).getFirst();
    final Unit ownCargo = infantry(gameData).create(1, germans(gameData)).getFirst();
    final Unit fighter = fighter(gameData).create(1, germans(gameData)).getFirst();
    alliedCargo.setTransportedBy(transport);
    ownCargo.setTransportedBy(transport);

    final ProBattleResult result =
        new ProOddsCalculator(battleCalculator)
            .callBattleCalc(
                new ProData(),
                territory("4 Sea Zone", gameData),
                List.of(alliedCargo, ownCargo, transport, fighter),
                transport(gameData).create(1, russians(gameData)),
                List.of());

    assertThat(result.getAverageAttackersRemaining())
        .containsExactlyInAnyOrder(ownCargo, transport, fighter);
    assertThat(result.getTuvSwing()).isEqualTo(8);
  }

  @Test
  void ownCargoAboardAnAllysTransportCanBeTheOnlyAttacker() {
    final Unit alliedTransport =
        transport(gameData).create(1, gameData.getPlayerList().getPlayerId("Japanese")).getFirst();
    final Unit ownCargo = infantry(gameData).create(1, germans(gameData)).getFirst();
    ownCargo.setTransportedBy(alliedTransport);
    final IBattleCalculator battleCalculator = mockCalculator();

    new ProOddsCalculator(battleCalculator)
        .callBattleCalc(
            new ProData(),
            territory("4 Sea Zone", gameData),
            List.of(ownCargo),
            transport(gameData).create(1, russians(gameData)),
            List.of());

    verify(battleCalculator)
        .calculate(
            any(),
            any(),
            any(),
            eq(List.of(ownCargo)),
            any(),
            any(),
            any(),
            anyBoolean(),
            anyInt());
  }

  private static IBattleCalculator mockCalculator() {
    final IBattleCalculator battleCalculator = mock(IBattleCalculator.class);
    when(battleCalculator.calculate(
            any(), any(), any(), any(), any(), any(), any(), anyBoolean(), anyInt()))
        .thenReturn(mock(AggregateResults.class));
    return battleCalculator;
  }
}
