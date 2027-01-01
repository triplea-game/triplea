package games.strategy.triplea.ai.pro;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.americans;
import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.bomber;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.carrier;
import static games.strategy.triplea.delegate.GameDataTestUtil.destroyer;
import static games.strategy.triplea.delegate.GameDataTestUtil.factory;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.italians;
import static games.strategy.triplea.delegate.GameDataTestUtil.japanese;
import static games.strategy.triplea.delegate.GameDataTestUtil.makeGameLowLuck;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static games.strategy.triplea.delegate.GameDataTestUtil.unitType;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.google.common.base.Splitter;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.MutableProperty;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.player.PlayerBridge;
import games.strategy.triplea.Constants;
import games.strategy.triplea.ai.pro.data.ProBattleResult;
import games.strategy.triplea.ai.pro.data.ProTerritory;
import games.strategy.triplea.ai.pro.simulate.ProSimulateTurnUtils;
import games.strategy.triplea.attachments.PlayerAttachment;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.PurchaseDelegate;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.Test;
import org.sonatype.goodies.prefs.memory.MemoryPreferences;
import org.triplea.java.collections.CollectionUtils;

class ProCombatMoveAiTest {
  private final GameData gameData = TestMapGameData.LHTR.getGameData();

  @Test
  void smallLandingThatCantBeHeldIsNotValuable() {
    final ProTerritory newGuinea =
        new ProTerritory(territory("New Guinea", gameData), new ProData());
    newGuinea.setCanHold(false);

    assertThat(ProCombatMoveAi.isValuableLanding(newGuinea, true)).isFalse();
  }

  @Test
  void smallLandingThatCanBeHeldIsValuable() {
    final ProTerritory newGuinea =
        new ProTerritory(territory("New Guinea", gameData), new ProData());
    newGuinea.setCanHold(true);

    assertThat(ProCombatMoveAi.isValuableLanding(newGuinea, true)).isTrue();
  }

  @Test
  void factoryThatCantBeHeldAndLosesTuvIsValuableOnHard() {
    final ProTerritory southernEurope =
        new ProTerritory(territory("Southern Europe", gameData), new ProData());
    southernEurope.setCanHold(false);
    southernEurope.setBattleResult(battleResult(99, -5, true));

    assertThat(ProCombatMoveAi.isValuableLanding(southernEurope, false)).isTrue();
  }

  @Test
  void factoryThatCantBeHeldAndLosesTuvIsNotValuableOnBeta() {
    final ProTerritory southernEurope =
        new ProTerritory(territory("Southern Europe", gameData), new ProData());
    southernEurope.setCanHold(false);
    southernEurope.setBattleResult(battleResult(99, -5, true));

    assertThat(ProCombatMoveAi.isValuableLanding(southernEurope, true)).isFalse();
  }

  @Test
  void factoryThatCantBeHeldButGainsTuvIsValuable() {
    final ProTerritory southernEurope =
        new ProTerritory(territory("Southern Europe", gameData), new ProData());
    southernEurope.setCanHold(false);
    southernEurope.setBattleResult(battleResult(99, 5, true));

    assertThat(ProCombatMoveAi.isValuableLanding(southernEurope, true)).isTrue();
  }

  @Test
  void factoryThatCanBeHeldIsValuable() {
    final ProTerritory southernEurope =
        new ProTerritory(territory("Southern Europe", gameData), new ProData());
    southernEurope.setCanHold(true);

    assertThat(ProCombatMoveAi.isValuableLanding(southernEurope, true)).isTrue();
  }

  @Test
  void bomberIsSparedWhenAttackStillWinsAndRaidOutweighsLostSwing() {
    final ProBattleResult withBomber = battleResult(99, 10, true);
    final ProBattleResult withoutBomber = battleResult(97, 8, true);

    assertThat(ProCombatMoveAi.canSpareBomberForRaid(withBomber, withoutBomber, 95, 3)).isTrue();
  }

  @Test
  void bomberIsKeptWhenAttackNoLongerWins() {
    final ProBattleResult withBomber = battleResult(96, 10, true);
    final ProBattleResult withoutBomber = battleResult(90, 9, true);

    assertThat(ProCombatMoveAi.canSpareBomberForRaid(withBomber, withoutBomber, 95, 3)).isFalse();
  }

  @Test
  void bomberIsKeptWhenNoLandUnitWouldSurviveToCapture() {
    final ProBattleResult withBomber = battleResult(99, 10, true);
    final ProBattleResult withoutBomber = battleResult(99, 10, false);

    assertThat(ProCombatMoveAi.canSpareBomberForRaid(withBomber, withoutBomber, 95, 3)).isFalse();
  }

  @Test
  void bomberIsKeptWhenLostSwingExceedsRaidDamage() {
    final ProBattleResult withBomber = battleResult(99, 10, true);
    final ProBattleResult withoutBomber = battleResult(99, 6, true);

    assertThat(ProCombatMoveAi.canSpareBomberForRaid(withBomber, withoutBomber, 95, 3)).isFalse();
  }

  @Test
  void planeGoesToTheMostValuableAttackThatIsNotYetSure() {
    final ProTerritory ukraine = attack("Ukraine S.S.R.", 21, 70);
    final ProTerritory karelia = attack("Karelia S.S.R.", 10, 50);
    final ProTerritory westRussia = attack("West Russia", 58, 97);

    assertThat(ProCombatMoveAi.mostValuableUnsureAttack(List.of(karelia, westRussia, ukraine), 90))
        .contains(ukraine);
  }

  @Test
  void noPickWhenEveryAttackIsSure() {
    final ProTerritory westRussia = attack("West Russia", 58, 97);

    assertThat(ProCombatMoveAi.mostValuableUnsureAttack(List.of(westRussia), 90)).isEmpty();
  }

  @Test
  void capitalDefenseDropsTheAttackDrawingTheMostUnitsFromAroundIt() {
    final Territory russia = territory("Russia", gameData);
    final Territory karelia = territory("Karelia S.S.R.", gameData);
    final Territory westRussia = territory("West Russia", gameData);
    final Map<Territory, ProTerritory> attackMap =
        Map.of(
            karelia, attackWithUnits(karelia, 2, 10, russia),
            westRussia, attackWithUnits(westRussia, 4, 10, russia));

    assertThat(findAttackNearCapital(russia, attackMap, null)).contains(westRussia);
  }

  @Test
  void capitalDefenseSparesTheRetakeOfTheCapitalItself() {
    final Territory russia = territory("Russia", gameData);
    final Territory karelia = territory("Karelia S.S.R.", gameData);
    final Map<Territory, ProTerritory> attackMap =
        Map.of(
            russia, attackWithUnits(russia, 6, 10, russia),
            karelia, attackWithUnits(karelia, 1, 10, russia));

    assertThat(findAttackNearCapital(russia, attackMap, russia)).contains(karelia);
  }

  @Test
  void capitalDefenseDropsNothingWhenNoAttackUsesUnitsFromAroundIt() {
    final Territory russia = territory("Russia", gameData);
    final Territory germany = territory("Germany", gameData);
    final Territory karelia = territory("Karelia S.S.R.", gameData);
    final Map<Territory, ProTerritory> attackMap =
        Map.of(karelia, attackWithUnits(karelia, 3, 10, germany));

    assertThat(findAttackNearCapital(russia, attackMap, null)).isEmpty();
  }

  @Test
  void retakenCapitalDropsAttacksDrawingFromAroundItUntilItHolds() {
    final Territory russia = territory("Russia", gameData);
    final Territory karelia = territory("Karelia S.S.R.", gameData);
    final Territory westRussia = territory("West Russia", gameData);
    final ProTerritory retake = attackWithUnits(russia, 6, 10, russia);
    final ProTerritory kareliaAttack = attackWithUnits(karelia, 2, 10, russia);
    final ProTerritory westRussiaAttack = attackWithUnits(westRussia, 4, 10, russia);
    final List<ProTerritory> prioritized =
        new ArrayList<>(List.of(retake, kareliaAttack, westRussiaAttack));

    ProCombatMoveAi.dropAttacksUntilCapitalHolds(
        russia,
        Map.of(russia, retake, karelia, kareliaAttack, westRussia, westRussiaAttack),
        prioritized,
        unitOrigins::get,
        attacks -> !attacks.contains(westRussiaAttack));

    assertThat(prioritized).containsExactly(retake, kareliaAttack);
    assertThat(westRussiaAttack.getUnits()).isEmpty();
  }

  @Test
  void retakenCapitalKeepsTheRetakeWhenItNeverHolds() {
    final Territory russia = territory("Russia", gameData);
    final Territory karelia = territory("Karelia S.S.R.", gameData);
    final ProTerritory retake = attackWithUnits(russia, 6, 10, russia);
    final ProTerritory kareliaAttack = attackWithUnits(karelia, 2, 10, russia);
    final List<ProTerritory> prioritized = new ArrayList<>(List.of(retake, kareliaAttack));

    ProCombatMoveAi.dropAttacksUntilCapitalHolds(
        russia,
        Map.of(russia, retake, karelia, kareliaAttack),
        prioritized,
        unitOrigins::get,
        attacks -> false);

    assertThat(prioritized).containsExactly(retake);
    assertThat(retake.getUnits()).hasSize(6);
  }

  @Test
  void hardBetaRetakesItsCapitalWithALanding() {
    gameData.getMap().getTerritories().forEach(t -> removeFrom(t, t.getUnits()));
    final GamePlayer british = british(gameData);
    final Territory unitedKingdom = territory("United Kingdom", gameData);
    final Territory norway = territory("Norway", gameData);
    unitedKingdom.setOwner(germans(gameData));
    norway.setOwner(british);
    addTo(unitedKingdom, unitType("infantry", gameData).create(1, germans(gameData)));
    addTo(norway, unitType("armour", gameData).create(4, british));
    addTo(territory("3 Sea Zone", gameData), unitType("transport", gameData).create(4, british));

    moveBritishInCombat(new ProAi("British", "Hard Beta (AI)", true));

    assertThat(unitedKingdom.getMatches(Matches.unitIsOwnedBy(british))).isNotEmpty();
  }

  /// The infantry and tank that take Norway hold it against the one German tank that can reach it,
  /// but wouldn't if the British battleships fired at them.
  @Test
  void ownBattleshipsAreNotCountedInTheEnemysCounterAttack() {
    makeGameLowLuck(gameData);
    final GamePlayer british = british(gameData);
    final Territory norway = territory("Norway", gameData);
    final Territory belorussia = territory("Belorussia", gameData);
    final Territory unitedKingdom = territory("United Kingdom", gameData);
    for (final Territory t : gameData.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (!t.isWater() && !t.getOwner().isNull()) {
        t.setOwner(british);
      }
    }
    norway.setOwner(germans(gameData));
    belorussia.setOwner(germans(gameData));
    addTo(belorussia, unitType("armour", gameData).create(1, germans(gameData)));
    addTo(unitedKingdom, unitType("infantry", gameData).create(1, british));
    addTo(unitedKingdom, unitType("armour", gameData).create(1, british));
    addTo(territory("3 Sea Zone", gameData), unitType("transport", gameData).create(1, british));
    addTo(territory("3 Sea Zone", gameData), unitType("battleship", gameData).create(8, british));

    moveBritishInCombat(new ProAi("British", "Hard (AI)"));

    assertThat(norway.getMatches(Matches.unitIsOwnedBy(british))).hasSize(2);
  }

  /// The tank that takes Libya can hold it against the two infantry the German transport can bring,
  /// but not if the German battleships fire at it.
  @Test
  void enemyBattleshipsAreCountedInTheEnemysCounterAttack() {
    makeGameLowLuck(gameData);
    final GamePlayer british = british(gameData);
    final Territory libya = territory("Libya", gameData);
    final Territory angloEgypt = territory("Anglo Egypt", gameData);
    final Territory southernEurope = territory("Southern Europe", gameData);
    final Territory seaZone14 = territory("14 Sea Zone", gameData);
    for (final Territory t : gameData.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (!t.isWater() && !t.getOwner().isNull()) {
        t.setOwner(british);
      }
    }
    libya.setOwner(germans(gameData));
    southernEurope.setOwner(germans(gameData));
    addTo(southernEurope, unitType("infantry", gameData).create(2, germans(gameData)));
    addTo(seaZone14, unitType("transport", gameData).create(1, germans(gameData)));
    addTo(seaZone14, unitType("battleship", gameData).create(8, germans(gameData)));
    addTo(angloEgypt, unitType("armour", gameData).create(1, british));

    moveBritishInCombat(new ProAi("British", "Hard (AI)"));

    assertThat(libya.getMatches(Matches.unitIsOwnedBy(british))).isEmpty();
  }

  @Test
  void cheapestAttackGivesWayWhenAMoreValuableOneIsDropped() {
    final ProTerritory berlin = attack("Germany", 226, 50);
    final ProTerritory ukraine = attack("Ukraine S.S.R.", 30, 90);
    final ProTerritory norway = attack("Norway", 15, 90);

    assertThat(
            ProCombatMoveAi.findCheapestAttackBelowADroppedOne(
                List.of(berlin, ukraine, norway), List.of(ukraine, norway)))
        .contains(norway);
  }

  @Test
  void attackIsLeftOutWhenItsUnitsGainMoreInTheOthers() {
    final ProTerritory ukraine = attack("Ukraine S.S.R.", 30, 75);
    final ProTerritory norway = attack("Norway", 15, 90);

    assertThat(
            ProCombatMoveAi.leaveOutAttacksThatCostTheOthers(
                List.of(ukraine, norway), 20, trial -> trial.contains(ukraine) ? 25 : 10))
        .containsExactly(ukraine);
  }

  @Test
  void attackIsKeptWhenItGainsMoreThanItCostsTheOthers() {
    final ProTerritory ukraine = attack("Ukraine S.S.R.", 30, 75);
    final ProTerritory norway = attack("Norway", 15, 90);

    assertThat(
            ProCombatMoveAi.leaveOutAttacksThatCostTheOthers(
                List.of(ukraine, norway), 20, trial -> trial.contains(ukraine) ? 19 : 10))
        .containsExactly(ukraine, norway);
  }

  /// The bomber is needed on Formosa, but would save more fighters against the American destroyers.
  /// All planes that attack those can only land on Wake Island, where the Americans can land too,
  /// so that attack is called off. The factory lets the planes fly that far, and the ships in 36
  /// Sea Zone guard the transport.
  @Test
  void hardBetaMakesTheAttackItLeftOutForOneThatItCallsOff() throws Exception {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    makeGameLowLuck(ww2v3);
    final GamePlayer japanese = japanese(ww2v3);
    final GamePlayer americans = americans(ww2v3);
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (!t.isWater() && !t.getOwner().isNull()) {
        t.setOwner(japanese);
      }
    }
    for (final String base : List.of("Hawaiian Islands", "Okinawa", "Iwo Jima", "Midway")) {
      territory(base, ww2v3).setOwner(americans);
      addTo(territory(base, ww2v3), infantry(ww2v3).create(8, americans));
    }
    addTo(territory("56 Sea Zone", ww2v3), transport(ww2v3).create(4, americans));
    addTo(territory("56 Sea Zone", ww2v3), unitType("battleship", ww2v3).create(3, americans));
    addTo(territory("52 Sea Zone", ww2v3), destroyer(ww2v3).create(3, americans));
    final Territory formosa = territory("Formosa", ww2v3);
    formosa.setOwner(americans);
    TerritoryAttachment.getOrThrow(formosa).getPropertyOrThrow("production").setValue(0);
    addTo(formosa, infantry(ww2v3).create(1, americans));
    addTo(territory("Japan", ww2v3), infantry(ww2v3).create(5, japanese));
    addTo(territory("Japan", ww2v3), fighter(ww2v3).create(3, japanese));
    addTo(territory("Wake Island", ww2v3), factory(ww2v3).create(1, japanese));
    addTo(territory("Suiyuan", ww2v3), bomber(ww2v3).create(1, japanese));
    addTo(territory("36 Sea Zone", ww2v3), destroyer(ww2v3).create(4, japanese));
    addTo(territory("60 Sea Zone", ww2v3), transport(ww2v3).create(1, japanese));
    addTo(territory("60 Sea Zone", ww2v3), infantry(ww2v3).create(2, japanese));

    moveInCombat(
        new ProAi("Japanese", "Hard Beta (AI)", true), ww2v3, japanese, "japaneseCombatMove");

    assertThat(formosa.getMatches(Matches.unitIsOwnedBy(japanese))).isNotEmpty();
  }

  @Test
  void noAttackGivesWayForACheaperDroppedOne() {
    final ProTerritory berlin = attack("Germany", 226, 90);
    final ProTerritory norway = attack("Norway", 15, 50);

    assertThat(
            ProCombatMoveAi.findCheapestAttackBelowADroppedOne(
                List.of(berlin, norway), List.of(berlin)))
        .isEmpty();
  }

  private ProTerritory attackInReachOf(final String name, final double value, final Unit unit) {
    final ProTerritory attack = attack(name, value, 90);
    attack.getMaxUnits().add(unit);
    return attack;
  }

  @Test
  void aBattleIsChosenWithoutWhenItSharesUnitsWithLaterOnesWorthMoreTogether() {
    final Unit bomber = unitType("bomber", gameData).create(1, russians(gameData)).get(0);
    final Unit tank = unitType("armour", gameData).create(1, russians(gameData)).get(0);
    final ProTerritory berlin = attackInReachOf("Germany", 24, bomber);
    final ProTerritory ukraine = attackInReachOf("Ukraine S.S.R.", 19, bomber);
    final ProTerritory norway = attackInReachOf("Norway", 15, bomber);
    final ProTerritory belorussia = attackInReachOf("Belorussia", 20, tank);
    final List<ProTerritory> candidates = List.of(berlin, ukraine, norway, belorussia);

    assertThat(ProCombatMoveAi.findBattlesThatCrowdOutMore(candidates, List.of(berlin), Set.of()))
        .containsExactly(berlin);
    // Ukraine alone is worth less than Berlin, and Belorussia needs none of Berlin's units
    assertThat(
            ProCombatMoveAi.findBattlesThatCrowdOutMore(
                candidates, List.of(berlin), Set.of(norway)))
        .isEmpty();
  }

  @Test
  void aBattleIsNotChosenWithoutForBattlesThatWereTriedBeforeIt() {
    final Unit bomber = unitType("bomber", gameData).create(1, russians(gameData)).get(0);
    final ProTerritory berlin = attackInReachOf("Germany", 24, bomber);
    final ProTerritory ukraine = attackInReachOf("Ukraine S.S.R.", 19, bomber);
    final ProTerritory norway = attackInReachOf("Norway", 15, bomber);

    assertThat(
            ProCombatMoveAi.findBattlesThatCrowdOutMore(
                List.of(berlin, ukraine, norway), List.of(norway), Set.of()))
        .isEmpty();
  }

  /// Poland is worth the most and needs all four tanks. Ukraine and Bulgaria Romania need two each
  /// and are worth more together.
  @Test
  void hardBetaGivesUpABattleForTwoThatAreWorthMoreTogether() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    makeGameLowLuck(ww2v3);
    final GamePlayer british = british(ww2v3);
    final GamePlayer germans = germans(ww2v3);
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (!t.isWater() && !t.getOwner().isNull()) {
        t.setOwner(british);
      }
    }
    final Territory poland = territory("Poland", ww2v3);
    final Territory ukraine = territory("Ukraine", ww2v3);
    final Territory bulgaria = territory("Bulgaria Romania", ww2v3);
    for (final Territory t : List.of(poland, ukraine, bulgaria)) {
      t.setOwner(germans);
    }
    addTo(poland, infantry(ww2v3).create(3, germans));
    addTo(ukraine, unitType("artillery", ww2v3).create(1, germans));
    addTo(bulgaria, unitType("artillery", ww2v3).create(1, germans));
    addTo(territory("Belorussia", ww2v3), armour(ww2v3).create(4, british));

    moveInCombat(new ProAi("British", "Hard Beta (AI)", true), ww2v3, british, "britishCombatMove");

    assertThat(ukraine.getMatches(Matches.unitIsOwnedBy(british))).hasSize(2);
    assertThat(bulgaria.getMatches(Matches.unitIsOwnedBy(british))).hasSize(2);
    assertThat(poland.getMatches(Matches.unitIsOwnedBy(british))).isEmpty();
  }

  @Test
  void anAttackLeftWithoutUnitsAddsNoValueToItsPlan() {
    final Unit tank = unitType("armour", gameData).create(1, russians(gameData)).get(0);
    final ProTerritory made = attackInReachOf("Germany", 5, tank);
    made.addUnit(tank);
    final ProTerritory dropped = attackInReachOf("Norway", 3, tank);

    assertThat(ProCombatMoveAi.totalValueOfAttacksMade(List.of(made, dropped))).isEqualTo(5);
  }

  /// Like Germany's usual first turn, but with East Poland too strong to attack. The infantry in
  /// Karelia, Belorussia and Eastern Ukraine are all needed to win both battles, and Moscow,
  /// Archangel and the Caucasus can replace them.
  @Test
  void hardBetaAttacksWithBorderGuardsThatCanBeReplaced() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final Territory baltic = territory("Baltic States", ww2v3);
    final Territory ukraine = territory("Ukraine", ww2v3);
    final Territory eastPoland = territory("East Poland", ww2v3);
    giveToGermans(baltic, 3, 1, 1);
    giveToGermans(ukraine, 2, 1, 2);
    giveToGermans(eastPoland, 4, 0, 3);
    for (final String name : List.of("Belorussia", "Eastern Ukraine")) {
      addTo(territory(name, ww2v3), unitType("armour", ww2v3).create(1, russians(ww2v3)));
    }

    moveInCombat(
        new ProAi("Russians", "Hard Beta (AI)", true), ww2v3, russians(ww2v3), "russianCombatMove");

    assertThat(baltic.getMatches(Matches.unitIsOwnedBy(russians(ww2v3)))).isNotEmpty();
    assertThat(ukraine.getMatches(Matches.unitIsOwnedBy(russians(ww2v3)))).isNotEmpty();
  }

  /// The Americans in Algeria retake France, so the land units sent there are lost. Berlin can do
  /// without the infantry, since the tanks can come home through the Balkans to hold it.
  @Test
  void hardBetaTakesATerritoryItCantHoldWithInfantryAndKeepsItsTanks() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    makeGameLowLuck(ww2v3);
    final GamePlayer germans = germans(ww2v3);
    final GamePlayer americans = americans(ww2v3);
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (!t.isWater() && !t.getOwner().isNull()) {
        t.setOwner(germans);
      }
    }
    final Territory france = territory("France", ww2v3);
    final Territory algeria = territory("Morocco Algeria", ww2v3);
    final Territory fleet = territory("13 Sea Zone", ww2v3);
    final Territory poland = territory("Poland", ww2v3);
    france.setOwner(americans);
    algeria.setOwner(americans);
    territory("Northwestern Europe", ww2v3).setOwner(americans);
    poland.setOwner(russians(ww2v3));
    addTo(france, infantry(ww2v3).create(2, americans));
    addTo(algeria, infantry(ww2v3).create(12, americans));
    addTo(algeria, armour(ww2v3).create(12, americans));
    addTo(fleet, transport(ww2v3).create(12, americans));
    addTo(fleet, destroyer(ww2v3).create(6, americans));
    addTo(poland, infantry(ww2v3).create(8, russians(ww2v3)));
    addTo(poland, armour(ww2v3).create(4, russians(ww2v3)));
    addTo(territory("Germany", ww2v3), infantry(ww2v3).create(9, germans));
    addTo(territory("Germany", ww2v3), fighter(ww2v3).create(2, germans));
    addTo(territory("Italy", ww2v3), armour(ww2v3).create(8, germans));

    moveInCombat(new ProAi("Germans", "Hard Beta (AI)", true), ww2v3, germans, "germanCombatMove");

    assertThat(france.getMatches(Matches.unitIsLand().and(Matches.unitIsOwnedBy(germans))))
        .extracting(u -> u.getType().getName())
        .isNotEmpty()
        .containsOnly("infantry");
  }

  /// India's lone infantry can only walk into Burma, which is worth less than Yunnan's fighter.
  /// Yunnan needs all three infantry in reach, and nothing can replace the one in Burma.
  @Test
  void hardBetaOpensACheapBorderForABetterAttack() {
    final GameData ww2v3 = emptyMapWithChinaIn("Yunnan");
    addTo(territory("India", ww2v3), infantry(ww2v3).create(1, british(ww2v3)));
    addTo(territory("Burma", ww2v3), infantry(ww2v3).create(1, japanese(ww2v3)));
    addTo(
        territory("French Indo-China Thailand", ww2v3), infantry(ww2v3).create(2, japanese(ww2v3)));
    addTo(territory("Kwangtung", ww2v3), fighter(ww2v3).create(3, japanese(ww2v3)));

    moveInCombat(
        new ProAi("Japanese", "Hard Beta (AI)", true),
        ww2v3,
        japanese(ww2v3),
        "japaneseCombatMove");

    assertThat(attackersIn("Yunnan", ww2v3)).filteredOn("infantry"::equals).hasSize(3);
  }

  /// Taking Yunnan frees the guards. Sudan's fighter is worth more than West Africa, but it takes
  /// all of French Equatorial Africa's infantry and Egypt's only one, and leaves Egypt's factory
  /// to the British next door.
  @Test
  void hardBetaKeepsTheOnlyGuardOfAFactoryWhenItGivesUpACheapAttack() {
    final GameData ww2v3 = emptyMapWithChinaIn("Yunnan");
    final GamePlayer british = british(ww2v3);
    final GamePlayer japanese = japanese(ww2v3);
    addTo(territory("India", ww2v3), infantry(ww2v3).create(1, british));
    addTo(territory("Burma", ww2v3), infantry(ww2v3).create(1, japanese));
    addTo(territory("French Indo-China Thailand", ww2v3), infantry(ww2v3).create(2, japanese));
    addTo(territory("Kwangtung", ww2v3), fighter(ww2v3).create(3, japanese));
    final Territory egypt = territory("Egypt", ww2v3);
    final Territory sudan = territory("Anglo-Egypt Sudan", ww2v3);
    final Territory westAfrica = territory("French West Africa", ww2v3);
    final Territory transJordan = territory("Trans-Jordan", ww2v3);
    List.of(sudan, westAfrica, transJordan).forEach(t -> t.setOwner(british));
    addTo(egypt, factory(ww2v3).create(1, japanese));
    addTo(egypt, infantry(ww2v3).create(1, japanese));
    addTo(territory("French Equatorial Africa", ww2v3), infantry(ww2v3).create(3, japanese));
    addTo(transJordan, infantry(ww2v3).create(9, british));
    addTo(sudan, fighter(ww2v3).create(1, british));
    addTo(westAfrica, infantry(ww2v3).create(1, british));

    moveInCombat(
        new ProAi("Japanese", "Hard Beta (AI)", true), ww2v3, japanese, "japaneseCombatMove");

    assertThat(attackersIn("Yunnan", ww2v3)).isNotEmpty();
    assertThat(attackersIn("Egypt", ww2v3)).contains("infantry");
  }

  /// The plane in Kiangsu reaches both battles, the one in Burma only Yunnan. Russia's tanks retake
  /// Buryatia, whose lone infantry the ones from Manchuria beat without planes, and nobody retakes
  /// Yunnan.
  @Test
  void hardBetaSendsPlanesToTheBetterAttackBeforeOneItCantHold() {
    final GameData ww2v3 = emptyMapWithChinaIn("Yunnan");
    final GamePlayer russians = russians(ww2v3);
    territory("Buryatia S.S.R.", ww2v3).setOwner(russians);
    territory("Soviet Far East", ww2v3).setOwner(russians);
    addTo(territory("Buryatia S.S.R.", ww2v3), infantry(ww2v3).create(1, russians));
    addTo(territory("Soviet Far East", ww2v3), armour(ww2v3).create(5, russians));
    addTo(territory("Manchuria", ww2v3), infantry(ww2v3).create(5, japanese(ww2v3)));
    addTo(territory("India", ww2v3), infantry(ww2v3).create(1, british(ww2v3)));
    addTo(territory("Burma", ww2v3), infantry(ww2v3).create(1, japanese(ww2v3)));
    addTo(
        territory("French Indo-China Thailand", ww2v3), infantry(ww2v3).create(3, japanese(ww2v3)));
    addTo(territory("Kiangsu", ww2v3), fighter(ww2v3).create(1, japanese(ww2v3)));
    addTo(territory("Burma", ww2v3), fighter(ww2v3).create(1, japanese(ww2v3)));

    moveInCombat(
        new ProAi("Japanese", "Hard Beta (AI)", true),
        ww2v3,
        japanese(ww2v3),
        "japaneseCombatMove");

    assertThat(attackersIn("Yunnan", ww2v3)).filteredOn("fighter"::equals).hasSize(2);
    assertThat(attackersIn("Buryatia S.S.R.", ww2v3)).isNotEmpty().containsOnly("infantry");
  }

  /** WW2v3 1941 under low luck, all land Japanese and empty but {@code chinese} and India. */
  private static GameData emptyMapWithChinaIn(final String chinese) {
    final GameData data = TestMapGameData.WW2V3_1941.getGameData();
    makeGameLowLuck(data);
    for (final Territory t : data.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (!t.isWater() && !t.getOwner().isNull()) {
        t.setOwner(japanese(data));
      }
    }
    final GamePlayer china = data.getPlayerList().getPlayerId("Chinese");
    territory(chinese, data).setOwner(china);
    territory("India", data).setOwner(british(data));
    addTo(territory(chinese, data), infantry(data).create(2, china));
    addTo(territory(chinese, data), fighter(data).create(1, china));
    return data;
  }

  private static List<String> attackersIn(final String name, final GameData data) {
    return territory(name, data).getMatches(Matches.unitIsOwnedBy(japanese(data))).stream()
        .map(unit -> unit.getType().getName())
        .toList();
  }

  private static void giveToGermans(
      final Territory t, final int infantry, final int artillery, final int armour) {
    final GameData data = t.getData();
    removeFrom(t, t.getUnits());
    t.setOwner(germans(data));
    addTo(t, unitType("infantry", data).create(infantry, germans(data)));
    addTo(t, unitType("artillery", data).create(artillery, germans(data)));
    addTo(t, unitType("armour", data).create(armour, germans(data)));
  }

  /// Germany's 5 tanks next door retake Norway from anything the one transport can land.
  @Test
  void hardBetaLandsOnlyTheCheapestUnitInAnEmptyTerritoryItCantHold() {
    final GamePlayer british = british(gameData);
    final Territory norway = territory("Norway", gameData);
    final Territory karelia = territory("Karelia S.S.R.", gameData);
    final Territory unitedKingdom = territory("United Kingdom", gameData);
    for (final Territory t : gameData.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (!t.isWater() && !t.getOwner().isNull()) {
        t.setOwner(british);
      }
    }
    norway.setOwner(germans(gameData));
    karelia.setOwner(germans(gameData));
    addTo(karelia, unitType("armour", gameData).create(5, germans(gameData)));
    addTo(unitedKingdom, unitType("infantry", gameData).create(1, british));
    addTo(unitedKingdom, unitType("armour", gameData).create(1, british));
    addTo(territory("3 Sea Zone", gameData), unitType("transport", gameData).create(1, british));

    moveBritishInCombat(new ProAi("British", "Hard Beta (AI)", true));

    assertThat(norway.getMatches(Matches.unitIsOwnedBy(british)))
        .extracting(u -> u.getType().getName())
        .containsExactly("infantry");
  }

  /// The German cruisers reach every zone beside Norway, but not the one beside Morocco.
  @Test
  void hardBetaLandsElsewhereWhenTheEnemyFleetWouldSinkTheTransport() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    makeGameLowLuck(ww2v3);
    final GamePlayer british = british(ww2v3);
    final GamePlayer germans = germans(ww2v3);
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (!t.isWater() && !t.getOwner().isNull()) {
        t.setOwner(british);
      }
    }
    final Territory norway = territory("Norway", ww2v3);
    final Territory morocco = territory("Morocco Algeria", ww2v3);
    norway.setOwner(germans);
    morocco.setOwner(germans);
    addTo(norway, infantry(ww2v3).create(1, germans));
    addTo(territory("5 Sea Zone", ww2v3), unitType("cruiser", ww2v3).create(3, germans));
    addTo(territory("United Kingdom", ww2v3), infantry(ww2v3).create(1, british));
    addTo(territory("United Kingdom", ww2v3), armour(ww2v3).create(1, british));
    addTo(territory("United Kingdom", ww2v3), bomber(ww2v3).create(1, british));
    addTo(territory("8 Sea Zone", ww2v3), transport(ww2v3).create(1, british));

    moveInCombat(new ProAi("British", "Hard Beta (AI)", true), ww2v3, british, "britishCombatMove");

    assertThat(norway.getMatches(Matches.unitIsOwnedBy(british))).isEmpty();
    assertThat(morocco.getMatches(Matches.unitIsOwnedBy(british))).isNotEmpty();
  }

  /// The landing and the fighter beat the lone German fighter in Morocco without the bomber. At sea
  /// the bomber saves British ships and planes. The German tanks retake Morocco.
  @Test
  void hardBetaSendsABomberThatAWonLandingDoesNotNeedToTheSeaBattle() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    makeGameLowLuck(ww2v3);
    final GamePlayer british = british(ww2v3);
    final GamePlayer germans = germans(ww2v3);
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (!t.isWater() && !t.getOwner().isNull()) {
        t.setOwner(british);
      }
    }
    final Territory morocco = territory("Morocco Algeria", ww2v3);
    final Territory libya = territory("Libya", ww2v3);
    final Territory baltic = territory("5 Sea Zone", ww2v3);
    final Territory unitedKingdom = territory("United Kingdom", ww2v3);
    morocco.setOwner(germans);
    libya.setOwner(germans);
    addTo(morocco, fighter(ww2v3).create(1, germans));
    addTo(libya, armour(ww2v3).create(5, germans));
    addTo(baltic, unitType("cruiser", ww2v3).create(2, germans));
    addTo(baltic, transport(ww2v3).create(1, germans));
    addTo(unitedKingdom, infantry(ww2v3).create(1, british));
    addTo(unitedKingdom, unitType("artillery", ww2v3).create(1, british));
    addTo(unitedKingdom, fighter(ww2v3).create(2, british));
    addTo(unitedKingdom, bomber(ww2v3).create(1, british));
    addTo(territory("Egypt", ww2v3), infantry(ww2v3).create(1, british));
    addTo(territory("Egypt", ww2v3), fighter(ww2v3).create(1, british));
    addTo(territory("6 Sea Zone", ww2v3), destroyer(ww2v3).create(1, british));
    addTo(territory("8 Sea Zone", ww2v3), transport(ww2v3).create(1, british));

    moveInCombat(new ProAi("British", "Hard Beta (AI)", true), ww2v3, british, "britishCombatMove");

    assertThat(morocco.getMatches(Matches.unitIsOwnedBy(british)))
        .extracting(u -> u.getType().getName())
        .containsExactlyInAnyOrder("infantry", "artillery", "fighter");
    assertThat(baltic.getMatches(Matches.unitIsOwnedBy(british)))
        .extracting(u -> u.getType().getName())
        .containsExactlyInAnyOrder("destroyer", "fighter", "fighter", "bomber");
  }

  /// The Americans reach the zone beside Fukien but not the one the fleet starts in. The eight
  /// fighters could hold it, but the carrier has room for only two.
  @Test
  void hardBetaDoesNotLandWhereTheFleetHoldsOnlyWithMorePlanesThanItsCarriersTake() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    makeGameLowLuck(ww2v3);
    final GamePlayer japanese = japanese(ww2v3);
    final GamePlayer americans = americans(ww2v3);
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (!t.isWater() && !t.getOwner().isNull()) {
        t.setOwner(japanese);
      }
    }
    final Territory fukien = territory("Fukien", ww2v3);
    fukien.setOwner(americans);
    addTo(fukien, infantry(ww2v3).create(1, americans));
    final Territory americanZone = territory("52 Sea Zone", ww2v3);
    addTo(americanZone, unitType("battleship", ww2v3).create(2, americans));
    addTo(americanZone, carrier(ww2v3).create(2, americans));
    addTo(americanZone, fighter(ww2v3).create(4, americans));
    final Territory fleetZone = territory("36 Sea Zone", ww2v3);
    addTo(fleetZone, unitType("battleship", ww2v3).create(1, japanese));
    addTo(fleetZone, carrier(ww2v3).create(1, japanese));
    addTo(fleetZone, transport(ww2v3).create(1, japanese));
    addTo(territory("Philippine Islands", ww2v3), infantry(ww2v3).create(2, japanese));
    addTo(territory("Japan", ww2v3), fighter(ww2v3).create(8, japanese));

    moveInCombat(
        new ProAi("Japanese", "Hard Beta (AI)", true), ww2v3, japanese, "japaneseCombatMove");

    assertThat(attackersIn("61 Sea Zone", ww2v3)).isEmpty();
  }

  /// The fighter would sink the two transports that stay behind unless a battleship guards them.
  /// The other two are enough for the landing.
  @Test
  void hardBetaLeavesABattleshipWithTheTransportsThatDoNotLand() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    makeGameLowLuck(ww2v3);
    final GamePlayer japanese = japanese(ww2v3);
    final GamePlayer americans = americans(ww2v3);
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (!t.isWater() && !t.getOwner().isNull()) {
        t.setOwner(japanese);
      }
    }
    final Territory fukien = territory("Fukien", ww2v3);
    fukien.setOwner(americans);
    addTo(fukien, infantry(ww2v3).create(1, americans));
    final Territory airBase = territory("French Indo-China Thailand", ww2v3);
    airBase.setOwner(americans);
    addTo(airBase, infantry(ww2v3).create(6, americans));
    addTo(airBase, fighter(ww2v3).create(1, americans));
    final Territory fleetZone = territory("36 Sea Zone", ww2v3);
    addTo(fleetZone, unitType("battleship", ww2v3).create(3, japanese));
    addTo(fleetZone, transport(ww2v3).create(3, japanese));
    addTo(territory("Philippine Islands", ww2v3), infantry(ww2v3).create(2, japanese));

    moveInCombat(
        new ProAi("Japanese", "Hard Beta (AI)", true), ww2v3, japanese, "japaneseCombatMove");

    assertThat(attackersIn("61 Sea Zone", ww2v3))
        .containsExactlyInAnyOrder("battleship", "battleship", "transport");
  }

  /// Taking Northwestern Europe (2 PUs) breaks a German objective, but the tanks next door take it
  /// back before Germany collects its income. The planes sink the transport (7 PUs) meanwhile.
  @Test
  void hardBetaDoesNotGiveATransportForAnObjectiveTheEnemyRestoresInTime() {
    final GameData ww2v3 = westernFrontWithinReachOfPlanes();
    addTo(territory("France", ww2v3), infantry(ww2v3).create(10, germans(ww2v3)));

    moveInCombat(
        new ProAi("British", "Hard Beta (AI)", true), ww2v3, british(ww2v3), "britishCombatMove");

    assertThat(
            territory("Northwestern Europe", ww2v3)
                .getMatches(Matches.unitIsOwnedBy(british(ww2v3))))
        .isEmpty();
  }

  /// France is worth 6 PUs, and pays a British objective at the end of the British turn.
  @Test
  void hardBetaGivesATransportForAnObjectiveThatPaysBeforeTheEnemyMoves() {
    final GameData ww2v3 = westernFrontWithinReachOfPlanes();

    moveInCombat(
        new ProAi("British", "Hard Beta (AI)", true), ww2v3, british(ww2v3), "britishCombatMove");

    assertThat(territory("France", ww2v3).getMatches(Matches.unitIsOwnedBy(british(ww2v3))))
        .isNotEmpty();
  }

  /// A British transport can land in the west, in reach of German planes that would sink it. Tanks
  /// retake whatever it lands in. Germany owns all six territories of its first objective.
  private static GameData westernFrontWithinReachOfPlanes() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    makeGameLowLuck(ww2v3);
    final GamePlayer british = british(ww2v3);
    final GamePlayer germans = germans(ww2v3);
    final List<String> german =
        List.of(
            "France",
            "Northwestern Europe",
            "Germany",
            "Poland",
            "Czechoslovakia Hungary",
            "Bulgaria Romania",
            "Balkans");
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (!t.isWater() && !t.getOwner().isNull()) {
        t.setOwner(german.contains(t.getName()) ? germans : british);
      }
    }
    addTo(territory("Germany", ww2v3), armour(ww2v3).create(6, germans));
    addTo(territory("Germany", ww2v3), fighter(ww2v3).create(2, germans));
    addTo(territory("Germany", ww2v3), bomber(ww2v3).create(1, germans));
    addTo(territory("United Kingdom", ww2v3), infantry(ww2v3).create(2, british));
    addTo(territory("8 Sea Zone", ww2v3), transport(ww2v3).create(1, british));
    return ww2v3;
  }

  private void moveBritishInCombat(final ProAi ai) {
    moveInCombat(ai, gameData, british(gameData), "britishCombatMove");
  }

  private static void moveInCombat(
      final ProAi ai, final GameData data, final GamePlayer player, final String step) {
    initialize(ai, data, player, step);
    try {
      ai.move(false, data.getMoveDelegate(), data, player);
    } finally {
      // The battle calculator is shared by every ProAi; leave no game data behind for other tests.
      ai.stopGame();
    }
  }

  private static IDelegateBridge initialize(
      final ProAi ai, final GameData data, final GamePlayer player, final String step) {
    ClientSetting.setPreferences(new MemoryPreferences());
    final IDelegateBridge bridge = newDelegateBridge(player);
    advanceToStep(bridge, step);
    data.getMoveDelegate().setDelegateBridgeAndPlayer(bridge);
    final PlayerBridge playerBridge = mock(PlayerBridge.class);
    when(playerBridge.getGameData()).thenReturn(data);
    ai.initialize(playerBridge, player);
    return bridge;
  }

  private Optional<Territory> findAttackNearCapital(
      final Territory capital,
      final Map<Territory, ProTerritory> attackMap,
      final Territory spared) {
    return ProCombatMoveAi.findAttackDrawingMostUnitsNear(
        capital, attackMap, unitOrigins::get, spared);
  }

  private final Map<Unit, Territory> unitOrigins = new HashMap<>();

  private ProTerritory attackWithUnits(
      final Territory target, final int units, final double value, final Territory from) {
    final ProTerritory attack = new ProTerritory(target, new ProData());
    attack.setValue(value);
    for (final Unit u : unitType("infantry", gameData).create(units, russians(gameData))) {
      attack.addUnit(u);
      unitOrigins.put(u, from);
    }
    return attack;
  }

  private ProTerritory attack(
      final String name, final double value, final double capturePercentage) {
    final ProTerritory attack = new ProTerritory(territory(name, gameData), new ProData());
    attack.setValue(value);
    attack.setBattleResult(
        new ProBattleResult(
            capturePercentage, 1, true, List.of(), List.of(), 1, capturePercentage));
    return attack;
  }

  private static ProBattleResult battleResult(
      final double winPercentage, final double tuvSwing, final boolean hasLandUnitRemaining) {
    return new ProBattleResult(
        winPercentage, tuvSwing, hasLandUnitRemaining, List.of(), List.of(), 1);
  }

  @Test
  void tradingACapitalHeldByItsCaptorIsWorthNoCaptorIncome() {
    territory("Russia", gameData).setOwner(germans(gameData));

    assertThat(ProCombatMoveAi.tradedTerritoryWorth(territory("Russia", gameData), gameData))
        .isEqualTo((2 + 1) * 8);
  }

  @Test
  void tradingAnOwnerHeldCapitalIsWorthItsIncomeAndTreasury() {
    // Germany produces 10 with a factory; the Germans make 40 a turn and hold 40 PUs.
    assertThat(ProCombatMoveAi.tradedTerritoryWorth(territory("Germany", gameData), gameData))
        .isEqualTo((2 + 1) * 10 + 40 + 40);
  }

  @Test
  void enemyCapitalWhoseCaptureStopsItsIncomeIsBoosted() {
    assertThat(
            ProCombatMoveAi.isCapitalWorthBoosting(
                territory("Germany", gameData), british(gameData), gameData))
        .isTrue();
  }

  @Test
  void enemyCapitalWhoseCaptureKeepsItsIncomeIsNotBoosted()
      throws MutableProperty.InvalidValueException {
    final PlayerAttachment pa =
        new PlayerAttachment(Constants.PLAYER_ATTACHMENT_NAME, germans(gameData), gameData);
    pa.getPropertyOrThrow("retainCapitalProduceNumber").setValue(0);
    germans(gameData).addAttachment(Constants.PLAYER_ATTACHMENT_NAME, pa);

    assertThat(
            ProCombatMoveAi.isCapitalWorthBoosting(
                territory("Germany", gameData), british(gameData), gameData))
        .isFalse();
  }

  @Test
  void alliedCapitalHeldByTheEnemyIsBoosted() {
    territory("Russia", gameData).setOwner(germans(gameData));

    assertThat(
            ProCombatMoveAi.isCapitalWorthBoosting(
                territory("Russia", gameData), british(gameData), gameData))
        .isTrue();
  }

  @Test
  void ownCapitalWhoseLossKeepsItsIncomeIsNotDefendedAsCapital()
      throws MutableProperty.InvalidValueException {
    final PlayerAttachment pa =
        new PlayerAttachment(Constants.PLAYER_ATTACHMENT_NAME, british(gameData), gameData);
    pa.getPropertyOrThrow("retainCapitalProduceNumber").setValue(0);
    british(gameData).addAttachment(Constants.PLAYER_ATTACHMENT_NAME, pa);

    assertThat(
            ProCombatMoveAi.isCapitalWorthDefending(
                territory("United Kingdom", gameData), british(gameData), gameData))
        .isFalse();
  }

  @Test
  void enemyCapitalHeldByUsIsDefendedAsCapital() {
    territory("Germany", gameData).setOwner(british(gameData));

    assertThat(
            ProCombatMoveAi.isCapitalWorthDefending(
                territory("Germany", gameData), british(gameData), gameData))
        .isTrue();
  }

  @Test
  void alliedCapitalHeldByTheEnemyThatCanBeHeldIsBoostedAsATarget() {
    territory("Russia", gameData).setOwner(germans(gameData));
    final ProTerritory russia = new ProTerritory(territory("Russia", gameData), new ProData());
    russia.setCanHold(true);

    assertThat(ProCombatMoveAi.isCapitalWorthTargeting(russia, british(gameData), gameData))
        .isTrue();
  }

  @Test
  void alliedCapitalHeldByTheEnemyThatCantBeHeldIsNotBoostedAsATarget() {
    territory("Russia", gameData).setOwner(germans(gameData));
    final ProTerritory russia = new ProTerritory(territory("Russia", gameData), new ProData());
    russia.setCanHold(false);

    assertThat(ProCombatMoveAi.isCapitalWorthTargeting(russia, british(gameData), gameData))
        .isFalse();
  }

  @Test
  void bombardingShipIsNotFreeToBlockASeaZone() {
    final Unit battleship = unitType("battleship", gameData).create(1, british(gameData)).get(0);
    final ProTerritory landing =
        new ProTerritory(territory("Western Europe", gameData), new ProData());
    landing.getBombardTerritoryMap().put(battleship, territory("7 Sea Zone", gameData));

    assertThat(ProCombatMoveAi.findAttackingUnits(List.of(landing))).containsExactly(battleship);
  }

  @Test
  void unloadNextToEnemySubWithoutEscortIsBlocked() {
    final GameData g40 = TestMapGameData.GLOBAL1940.getGameData();
    final Territory germany = territory("Germany", g40);
    final Territory zone = seaZoneNextTo(germany, g40);
    removeFrom(zone, zone.getUnits());
    addTo(zone, unitType("submarine", g40).create(1, germans(g40)));

    assertThat(ProCombatMoveAi.isUnloadBlockedByEnemySubs(british(g40), germany, zone, List.of()))
        .isTrue();
  }

  @Test
  void unloadNextToEnemySubIsAllowedWithAWarshipPresentOrMovingIn() {
    final GameData g40 = TestMapGameData.GLOBAL1940.getGameData();
    final Territory germany = territory("Germany", g40);
    final Territory zone = seaZoneNextTo(germany, g40);
    removeFrom(zone, zone.getUnits());
    addTo(zone, unitType("submarine", g40).create(1, germans(g40)));
    final var destroyer = unitType("destroyer", g40).create(1, british(g40));

    assertThat(ProCombatMoveAi.isUnloadBlockedByEnemySubs(british(g40), germany, zone, destroyer))
        .isFalse();
    addTo(zone, destroyer);
    assertThat(ProCombatMoveAi.isUnloadBlockedByEnemySubs(british(g40), germany, zone, List.of()))
        .isFalse();
  }

  @Test
  void unloadIsNotBlockedWithoutSubsOrOntoAFriendlyTerritory() {
    final GameData g40 = TestMapGameData.GLOBAL1940.getGameData();
    final Territory germany = territory("Germany", g40);
    final Territory zone = seaZoneNextTo(germany, g40);
    removeFrom(zone, zone.getUnits());

    assertThat(ProCombatMoveAi.isUnloadBlockedByEnemySubs(british(g40), germany, zone, List.of()))
        .isFalse();

    addTo(zone, unitType("submarine", g40).create(1, germans(g40)));
    final Territory ownLand = territory("United Kingdom", g40);
    assertThat(ProCombatMoveAi.isUnloadBlockedByEnemySubs(british(g40), ownLand, zone, List.of()))
        .isFalse();
  }

  @Test
  void findsOnlyTheLandingsWhoseUnloadZoneHoldsUnescortedEnemySubs() {
    final GameData g40 = TestMapGameData.GLOBAL1940.getGameData();
    final Territory germany = territory("Germany", g40);
    final Territory zone = seaZoneNextTo(germany, g40);
    removeFrom(zone, zone.getUnits());
    addTo(zone, unitType("submarine", g40).create(1, germans(g40)));
    final Unit transport = unitType("transport", g40).create(1, british(g40)).iterator().next();
    final Unit infantry = unitType("infantry", g40).create(1, british(g40)).iterator().next();
    final ProTerritory blocked = new ProTerritory(germany, new ProData());
    blocked.getAmphibAttackMap().put(transport, List.of(infantry));
    blocked.getTransportTerritoryMap().put(transport, zone);
    final ProTerritory noAmphib = new ProTerritory(territory("France", g40), new ProData());

    final var attackMap = Map.of(germany, blocked, territory("France", g40), noAmphib);

    assertThat(ProCombatMoveAi.findLandingsBlockedByEnemySubs(british(g40), attackMap))
        .containsExactly(blocked);
  }

  @Test
  void raidTargetStateFollowsFactoryDamage() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final Territory germany = territory("Germany", ww2v3);
    final List<Unit> factories = germany.getMatches(Matches.unitCanProduceUnitsAndCanBeDamaged());
    final Unit factory = factories.get(0);

    assertThat(ProCombatMoveAi.raidTargetState(factories, germany))
        .isEqualTo(ProCombatMoveAi.RaidTargetState.PRODUCING);
    factory.setUnitDamage(10);
    assertThat(ProCombatMoveAi.raidTargetState(factories, germany))
        .isEqualTo(ProCombatMoveAi.RaidTargetState.IDLE_FACTORY);
    factory.setUnitDamage(20);
    assertThat(ProCombatMoveAi.raidTargetState(factories, germany))
        .isEqualTo(ProCombatMoveAi.RaidTargetState.MAX_DAMAGE);
    assertThat(ProCombatMoveAi.raidTargetState(List.of(), germany))
        .isEqualTo(ProCombatMoveAi.RaidTargetState.NO_TARGET);
  }

  /**
   * The purchase phase plans the attacks on a copy of the game and stores them for the real turn.
   */
  @Test
  void bomberPlannedToAirliftStillAirliftsOnceWhenTheStoredPlanIsReplayed() {
    final Map<Territory, ProTerritory> simulatedPlan = new HashMap<>();
    final GameData simulated = germanBomberFacingUndefendedEastPoland();
    final ProData proData = new ProData();
    proData.initializeSimulation(null, simulated, germans(simulated));
    final Unit bomber =
        territory("Germany", simulated).getMatches(Matches.unitIsStrategicBomber()).get(0);
    proData.getProTerritory(simulatedPlan, territory("East Poland", simulated)).addUnit(bomber);
    assertThat(movesMadeFor(simulatedPlan, simulated, proData)).hasSize(1);

    final GameData real = germanBomberFacingUndefendedEastPoland();
    final Map<Territory, ProTerritory> storedPlan =
        ProSimulateTurnUtils.transferMoveMap(proData, simulatedPlan, real, germans(real));
    proData.initializeSimulation(null, real, germans(real));
    final List<MoveDescription> moves = movesMadeFor(storedPlan, real, proData);

    assertThat(moves).hasSize(1);
    assertThat(moves.get(0).getRoute().getEnd()).isEqualTo(territory("East Poland", real));
    assertThat(moves.get(0).getUnits())
        .hasSize(2)
        .anyMatch(Matches.unitIsAirTransport())
        .anyMatch(Matches.unitIsAirTransportable());
  }

  private static GameData germanBomberFacingUndefendedEastPoland() {
    final GameData data = TestMapGameData.WW2V3_1941.getGameData();
    germans(data).getTechAttachment().setParatroopers("true");
    final Territory eastPoland = territory("East Poland", data);
    removeFrom(eastPoland, eastPoland.getUnits());
    return data;
  }

  private static List<MoveDescription> movesMadeFor(
      final Map<Territory, ProTerritory> plan, final GameData data, final ProData proData) {
    final AbstractProAi ai = mock(AbstractProAi.class);
    when(ai.getProData()).thenReturn(proData);
    final List<MoveDescription> moves = new ArrayList<>();
    final IMoveDelegate moveDelegate = mock(IMoveDelegate.class);
    when(moveDelegate.performMove(any()))
        .thenAnswer(
            invocation -> {
              moves.add(invocation.getArgument(0));
              return Optional.empty();
            });
    new ProCombatMoveAi(ai).doMove(plan, moveDelegate, data, germans(data));
    return moves;
  }

  private static Territory seaZoneNextTo(final Territory land, final GameData data) {
    return data.getMap().getNeighbors(land, Matches.territoryIsWater()).iterator().next();
  }

  /// The battleship makes the landing win for sure without the fighters.
  @Test
  void hardBetaSendsIdleFightersFromACarrierAlongWithTheLandingBesideIt() {
    final GameData ww2v3 = japaneseFleetBesideHawaii(3);

    moveInCombat(
        new ProAi("Japanese", "Hard Beta (AI)", true),
        ww2v3,
        japanese(ww2v3),
        "japaneseCombatMove");

    assertThat(
            territory("Hawaiian Islands", ww2v3).getMatches(Matches.unitIsOwnedBy(japanese(ww2v3))))
        .extracting(unit -> unit.getType().getName())
        .contains("infantry", "fighter");
  }

  /// A hit on the only infantry would leave the next one to a fighter.
  @Test
  void idleFightersStayOutOfABattleThatCouldCostThem() {
    assertThat(fightersJoiningALandingOf(3)).isNotEmpty();
    assertThat(fightersJoiningALandingOf(1)).isEmpty();
  }

  /// Three defenders kill at most three of the four infantry before the fighters can retreat.
  @Test
  void idleFightersJoinADoubtfulBattleThatCannotCostThemInTheFirstRound() {
    assertThat(fightersJoiningAnAttackByLandOfFourAgainst(3)).isNotEmpty();
    assertThat(fightersJoiningAnAttackByLandOfFourAgainst(4)).isEmpty();
  }

  /// The rules let the fighters retreat from a landing, but the AI stays while landed units fight.
  @Test
  void idleFightersStayOutOfADoubtfulLanding() {
    assertThat(fightersJoiningTheLanding(landingOfFourAgainst(3))).isEmpty();
  }

  private static List<Unit> fightersJoiningAnAttackByLandOfFourAgainst(final int defenders) {
    final GameData ww2v3 = landingOfFourAgainst(defenders);
    final List<Unit> fighters = territory("53 Sea Zone", ww2v3).getMatches(Matches.unitIsAir());
    return planesJoiningTheLanding(
        ww2v3,
        (ai, attack) -> {
          attack.getAmphibAttackMap().clear();
          ai.joinSafeBattles(
              List.of(attack), battle -> new ArrayList<>(fighters), ww2v3, japanese(ww2v3));
        });
  }

  private static GameData landingOfFourAgainst(final int defenders) {
    final GameData ww2v3 = japaneseFleetBesideHawaii(4);
    ww2v3.getProperties().set(Constants.PARTIAL_AMPHIBIOUS_RETREAT, true);
    addTo(
        territory("Hawaiian Islands", ww2v3),
        armour(ww2v3).create(defenders - 1, americans(ww2v3)));
    return ww2v3;
  }

  @Test
  void idleFightersStayOutOfABattleWithAnAaGun() {
    final GameData ww2v3 = japaneseFleetBesideHawaii(3);
    addTo(
        territory("Hawaiian Islands", ww2v3), unitType("aaGun", ww2v3).create(1, americans(ww2v3)));

    assertThat(fightersJoiningTheLanding(ww2v3)).isEmpty();
  }

  private static List<Unit> fightersJoiningALandingOf(final int infantry) {
    return fightersJoiningTheLanding(japaneseFleetBesideHawaii(infantry));
  }

  private static List<Unit> fightersJoiningTheLanding(final GameData ww2v3) {
    final List<Unit> fighters = territory("53 Sea Zone", ww2v3).getMatches(Matches.unitIsAir());
    return planesJoiningTheLanding(
        ww2v3,
        (ai, landing) ->
            ai.joinSafeBattles(
                List.of(landing), battle -> new ArrayList<>(fighters), ww2v3, japanese(ww2v3)));
  }

  @Test
  void idleFighterJoinsABattleOnTheWayToItsLanding() {
    assertThat(fightersFlyingByHawaii("57 Sea Zone", "57 Sea Zone")).isNotEmpty();
  }

  @Test
  void idleFighterStaysOutOfABattleTooFarFromItsLanding() {
    assertThat(fightersFlyingByHawaii("57 Sea Zone", "Manchuria")).isEmpty();
    assertThat(fightersFlyingByHawaii("Germany", "Germany")).isEmpty();
  }

  /// Only the noncombat move that the purchase phase simulates tells where the fighters are wanted.
  @Test
  void hardBetaSendsIdleFightersToABattleOnTheirWay() {
    final GameData ww2v3 = japaneseFleetBesideHawaii(3);
    final GamePlayer japanese = japanese(ww2v3);
    addTo(territory("Japan", ww2v3), factory(ww2v3).create(1, japanese));
    removeFrom(
        territory("53 Sea Zone", ww2v3),
        territory("53 Sea Zone", ww2v3).getMatches(Matches.unitIsAir()));
    addTo(territory("57 Sea Zone", ww2v3), carrier(ww2v3).create(1, japanese));
    addTo(territory("57 Sea Zone", ww2v3), fighter(ww2v3).create(2, japanese));
    for (final Territory t : ww2v3.getMap().getTerritoriesOwnedBy(japanese)) {
      if (!t.isWater() && !t.getName().equals("Japan")) {
        t.setOwner(ww2v3.getPlayerList().getNullPlayer());
      }
    }
    final ProAi ai = new ProAi("Japanese", "Hard Beta (AI)", true);
    final IDelegateBridge bridge = initialize(ai, ww2v3, japanese, "japanesePurchase");
    final PurchaseDelegate purchaseDelegate = (PurchaseDelegate) ww2v3.getDelegate("purchase");
    purchaseDelegate.setDelegateBridgeAndPlayer(bridge);
    try {
      ai.purchase(false, 20, purchaseDelegate, ww2v3, japanese);
      advanceToStep(bridge, "japaneseCombatMove");
      ai.move(false, ww2v3.getMoveDelegate(), ww2v3, japanese);
    } finally {
      ai.stopGame();
    }

    assertThat(territory("Hawaiian Islands", ww2v3).getMatches(Matches.unitIsAir())).isNotEmpty();
  }

  private static List<Unit> fightersFlyingByHawaii(final String from, final String to) {
    final GameData ww2v3 = japaneseFleetBesideHawaii(3);
    final List<Unit> fighters = fighter(ww2v3).create(2, japanese(ww2v3));
    addTo(territory(from, ww2v3), fighters);
    final Map<Unit, Territory> landings = new HashMap<>();
    fighters.forEach(fighter -> landings.put(fighter, territory(to, ww2v3)));
    return planesJoiningTheLanding(
        ww2v3,
        (ai, landing) ->
            ai.sendIdlePlanesOnTheWay(
                Map.of(landing.getTerritory(), landing), landings, ww2v3, japanese(ww2v3)));
  }

  private static List<Unit> planesJoiningTheLanding(
      final GameData ww2v3, final BiConsumer<ProCombatMoveAi, ProTerritory> sendPlanes) {
    ClientSetting.setPreferences(new MemoryPreferences());
    final ProData proData = new ProData(true);
    proData.initializeSimulation(null, ww2v3, japanese(ww2v3));
    final ProTerritory landing = new ProTerritory(territory("Hawaiian Islands", ww2v3), proData);
    final Territory zone = territory("53 Sea Zone", ww2v3);
    final List<Unit> landUnits = zone.getMatches(Matches.unitIsLand());
    landing.addUnits(landUnits);
    landing
        .getAmphibAttackMap()
        .put(zone.getMatches(Matches.unitIsSeaTransport()).get(0), landUnits);
    final ProAi ai = new ProAi("Japanese", "Hard Beta (AI)", true);
    final AbstractProAi planner = mock(AbstractProAi.class);
    when(planner.getProData()).thenReturn(proData);
    when(planner.getCalc()).thenReturn(ai.getCalc());
    try {
      ai.prepareData(ww2v3);
      sendPlanes.accept(new ProCombatMoveAi(planner), landing);
    } finally {
      ai.stopGame();
    }
    return CollectionUtils.getMatches(landing.getUnits(), Matches.unitIsAir());
  }

  @Test
  void hardBetaDoesNotAttackWithPlanesThatAreLostWhereTheyLand() {
    assertThat(fightersSentAgainstADestroyer(0)).isEmpty();
  }

  @Test
  void hardBetaAttacksWithPlanesThatItsTroopsProtectWhereTheyLand() {
    assertThat(fightersSentAgainstADestroyer(10)).isNotEmpty();
  }

  /// Norway is the only place where the fighters can land after an attack on 2 Sea Zone, and eight
  /// British infantry can land there.
  private static List<Unit> fightersSentAgainstADestroyer(final int infantryInNorway) {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    makeGameLowLuck(ww2v3);
    final GamePlayer germans = germans(ww2v3);
    final GamePlayer british = british(ww2v3);
    final Set<String> britishLand =
        Set.of("United Kingdom", "Iceland", "Greenland", "Eastern Canada");
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (!t.isWater() && !t.getOwner().isNull()) {
        t.setOwner(britishLand.contains(t.getName()) ? british : germans);
      }
    }
    final Territory norway = territory("Norway", ww2v3);
    addTo(norway, fighter(ww2v3).create(2, germans));
    addTo(norway, infantry(ww2v3).create(infantryInNorway, germans));
    addTo(territory("Germany", ww2v3), factory(ww2v3).create(1, germans));
    addTo(territory("Germany", ww2v3), infantry(ww2v3).create(8, germans));
    addTo(territory("United Kingdom", ww2v3), infantry(ww2v3).create(8, british));
    addTo(territory("8 Sea Zone", ww2v3), transport(ww2v3).create(4, british));
    final Territory target = territory("2 Sea Zone", ww2v3);
    addTo(target, destroyer(ww2v3).create(1, british));

    moveInCombat(new ProAi("Germans", "Hard Beta (AI)", true), ww2v3, germans, "germanCombatMove");

    return target.getMatches(Matches.unitIsOwnedBy(germans));
  }

  /// The fighter from Alaska can only land there, where eight Japanese infantry can land too. The
  /// other one can fly on to Hawaii, but alone it wins only 7 of 10 battles.
  @Test
  void hardBetaKeepsAPlaneThatIsLostWhereItLandsOutOfABattleThatIsDoubtfulWithoutIt() {
    final GamePlayer americans = americans(gameData);
    final GamePlayer japanese = japanese(gameData);
    final Set<String> americanLand =
        Set.of("Eastern United States", "Hawaiian Islands", "Alaska", "Soviet Far East");
    for (final Territory t : gameData.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (!t.isWater() && !t.getOwner().isNull()) {
        t.setOwner(americanLand.contains(t.getName()) ? americans : japanese);
      }
    }
    addTo(territory("Eastern United States", gameData), infantry(gameData).create(8, americans));
    addTo(territory("Hawaiian Islands", gameData), infantry(gameData).create(10, americans));
    final Unit alaskanFighter = fighter(gameData).create(americans);
    addTo(territory("Alaska", gameData), List.of(alaskanFighter));
    addTo(territory("Soviet Far East", gameData), fighter(gameData).create(1, americans));
    addTo(territory("Japan", gameData), infantry(gameData).create(8, japanese));
    addTo(territory("60 Sea Zone", gameData), transport(gameData).create(4, japanese));
    addTo(territory("60 Sea Zone", gameData), unitType("battleship", gameData).create(2, japanese));
    final Territory target = territory("62 Sea Zone", gameData);
    addTo(target, transport(gameData).create(1, japanese));

    moveInCombat(
        new ProAi("Americans", "Hard Beta (AI)", true), gameData, americans, "americanCombatMove");

    assertThat(target.getUnits()).doesNotContain(alaskanFighter);
  }

  @Test
  void hardBetaKeepsACarrierItDoesNotNeedOutOfTheEnemysReach() {
    assertThat(
            japaneseAttackersOf52SeaZone(
                HAWAII,
                "carrier fighter fighter destroyer destroyer destroyer",
                "battleship battleship"))
        .contains("fighter")
        .doesNotContain("carrier");
  }

  /// In the battle it would lose submarines and fighters first, and the enemy then sinks the
  // carrier.
  @Test
  void hardBetaDoesNotSendACarrierAsAHitThatItWouldNotTake() {
    assertThat(
            japaneseAttackersOf52SeaZone(
                HAWAII,
                "carrier fighter fighter fighter fighter submarine submarine submarine",
                "carrier battleship fighter fighter"))
        .contains("fighter")
        .doesNotContain("carrier");
  }

  @Test
  void hardBetaSendsACarrierWhoseHitPointDecidesTheBattle() {
    assertThat(
            japaneseAttackersOf52SeaZone(
                HAWAII,
                "carrier fighter fighter destroyer",
                "battleship destroyer transport transport transport"))
        .contains("fighter", "carrier");
  }

  @Test
  void hardBetaCallsOffAnAttackThatLosesMoreInTheReplyThanItGains() {
    assertThat(japaneseAttackersOf52SeaZone(HAWAII, "battleship", "destroyer")).isEmpty();
  }

  @Test
  void hardBetaAttacksWhenTheBattleGainsMoreThanTheReplyCosts() {
    assertThat(japaneseAttackersOf52SeaZone(HAWAII, "battleship", "cruiser transport transport"))
        .isNotEmpty();
  }

  @Test
  void hardBetaAttacksWithAFleetThatCantEscapeAnyway() {
    assertThat(japaneseAttackersOf52SeaZone(PACIFIC, "battleship", "destroyer")).isNotEmpty();
  }

  /// Alone it is lost wherever it goes, but not with the fleet that can meet it.
  @Test
  void hardBetaKeepsAShipThatIsSafeOnlyWithTheRestOfTheFleet() {
    assertThat(japaneseAttackersOf52SeaZone(PACIFIC, 3, "battleship", "destroyer")).isNotEmpty();
    assertThat(
            japaneseAttackersOf52SeaZone(
                PACIFIC,
                3,
                "battleship",
                "destroyer",
                "battleship battleship battleship destroyer destroyer destroyer"))
        .isEmpty();
  }

  /// An even battle that would leave the carriers bare. Without the planes on their decks they
  /// would look lost wherever they go.
  @Test
  void hardBetaKeepsCarriersHomeThatTheirPlanesCanDefend() {
    assertThat(
            japaneseAttackersOf52SeaZone(
                PACIFIC,
                1,
                "carrier carrier carrier fighter fighter fighter fighter destroyer destroyer",
                "carrier carrier fighter fighter fighter fighter"))
        .isEmpty();
  }

  private static final Set<String> HAWAII = Set.of("Hawaiian Islands");
  private static final Set<String> PACIFIC =
      Set.of(
          "Hawaiian Islands",
          "Iwo Jima",
          "Philippine Islands",
          "Wake Island",
          "Okinawa",
          "Formosa",
          "Caroline Islands",
          "Midway",
          "Soviet Far East");

  /// The Japanese fleet stands in 60 Sea Zone. American fighters reach 52 Sea Zone from Hawaii, but
  /// not every zone the fleet can go to.
  private static List<String> japaneseAttackersOf52SeaZone(
      final Set<String> fightersOn, final String fleet, final String target) {
    return japaneseAttackersOf52SeaZone(fightersOn, 6, fleet, target);
  }

  private static List<String> japaneseAttackersOf52SeaZone(
      final Set<String> fightersOn, final int fighters, final String fleet, final String target) {
    return japaneseAttackersOf52SeaZone(fightersOn, fighters, fleet, target, "");
  }

  /// The rest of the fleet stands in 36 Sea Zone, too far away to attack.
  private static List<String> japaneseAttackersOf52SeaZone(
      final Set<String> fightersOn,
      final int fighters,
      final String fleet,
      final String target,
      final String restOfFleet) {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    makeGameLowLuck(ww2v3);
    final GamePlayer japanese = japanese(ww2v3);
    final GamePlayer americans = americans(ww2v3);
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (!t.isWater() && !t.getOwner().isNull()) {
        t.setOwner(fightersOn.contains(t.getName()) ? americans : japanese);
      }
    }
    for (final String base : fightersOn) {
      addTo(territory(base, ww2v3), infantry(ww2v3).create(5, americans));
      addTo(territory(base, ww2v3), fighter(ww2v3).create(fighters, americans));
    }
    addTo(territory("Japan", ww2v3), infantry(ww2v3).create(5, japanese));
    for (final String ship : fleet.split(" ")) {
      addTo(territory("60 Sea Zone", ww2v3), unitType(ship, ww2v3).create(1, japanese));
    }
    for (final String ship : Splitter.on(' ').omitEmptyStrings().split(restOfFleet)) {
      addTo(territory("36 Sea Zone", ww2v3), unitType(ship, ww2v3).create(1, japanese));
    }
    final Territory zone = territory("52 Sea Zone", ww2v3);
    for (final String ship : target.split(" ")) {
      addTo(zone, unitType(ship, ww2v3).create(1, americans));
    }

    moveInCombat(
        new ProAi("Japanese", "Hard Beta (AI)", true), ww2v3, japanese, "japaneseCombatMove");

    return zone.getMatches(Matches.unitIsOwnedBy(japanese)).stream()
        .map(unit -> unit.getType().getName())
        .toList();
  }

  @Test
  void hardBetaDoesNotRaidWithABomberThatIsLostWhereItLands() {
    assertThat(bombersRaidingCanada(0)).isEmpty();
  }

  @Test
  void hardBetaRaidsWithABomberThatItsTroopsProtectWhereItLands() {
    assertThat(bombersRaidingCanada(10)).hasSize(1);
  }

  /// Greenland is the only place where the bomber can land after a raid, and eight British infantry
  /// can land there.
  private static List<Unit> bombersRaidingCanada(final int infantryInGreenland) {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    makeGameLowLuck(ww2v3);
    final GamePlayer germans = germans(ww2v3);
    final GamePlayer british = british(ww2v3);
    final Territory germany = territory("Germany", ww2v3);
    final Territory greenland = territory("Greenland", ww2v3);
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (!t.isWater() && !t.getOwner().isNull()) {
        t.setOwner(t.equals(germany) || t.equals(greenland) ? germans : british);
      }
    }
    addTo(germany, factory(ww2v3).create(1, germans));
    addTo(germany, infantry(ww2v3).create(10, germans));
    addTo(greenland, bomber(ww2v3).create(1, germans));
    addTo(greenland, infantry(ww2v3).create(infantryInGreenland, germans));
    addTo(territory("United Kingdom", ww2v3), infantry(ww2v3).create(8, british));
    addTo(territory("8 Sea Zone", ww2v3), transport(ww2v3).create(4, british));
    addTo(territory("8 Sea Zone", ww2v3), unitType("battleship", ww2v3).create(3, british));
    final Territory target = territory("Eastern Canada", ww2v3);
    addTo(target, factory(ww2v3).create(1, british));

    moveInCombat(new ProAi("Germans", "Hard Beta (AI)", true), ww2v3, germans, "germanCombatMove");

    return target.getMatches(Matches.unitIsOwnedBy(germans));
  }

  @Test
  void hardBetaOpensAnAttackOnACapitalThatAnAllyCanFinish() {
    assertThat(italianTanksAttackingRussia(4)).hasSize(5);
  }

  @Test
  void hardBetaDoesNotOpenAnAttackOnACapitalThatNoAllyCanFinish() {
    assertThat(italianTanksAttackingRussia(0)).isEmpty();
  }

  @Test
  void hardBetaDoesNotOpenAnAttackOnACapitalThatAnAllyTakesAnyway() {
    assertThat(italianTanksAttackingRussia(20)).isEmpty();
  }

  /// Eight Russian infantry in Russia, and five Italian tanks beside it, next to the German ones.
  private static List<Unit> italianTanksAttackingRussia(final int germanTanks) {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    makeGameLowLuck(ww2v3);
    final GamePlayer italians = italians(ww2v3);
    final GamePlayer germans = germans(ww2v3);
    final Territory russia = territory("Russia", ww2v3);
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (!t.isWater() && !t.getOwner().isNull() && !t.equals(russia)) {
        t.setOwner(germans);
      }
    }
    addTo(russia, factory(ww2v3).create(1, russians(ww2v3)));
    addTo(russia, infantry(ww2v3).create(8, russians(ww2v3)));
    final Territory belorussia = territory("Belorussia", ww2v3);
    addTo(belorussia, armour(ww2v3).create(5, italians));
    addTo(belorussia, armour(ww2v3).create(germanTanks, germans));

    moveInCombat(
        new ProAi("Italians", "Hard Beta (AI)", true), ww2v3, italians, "italianCombatMove");

    return russia.getMatches(Matches.unitIsOwnedBy(italians));
  }

  /** One American infantry on Hawaii; a carrier with two fighters and a landing force beside it. */
  private static GameData japaneseFleetBesideHawaii(final int infantry) {
    final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer japanese = japanese(ww2v3);
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (!t.isWater() && !t.getOwner().isNull()) {
        t.setOwner(japanese);
      }
    }
    final Territory hawaii = territory("Hawaiian Islands", ww2v3);
    hawaii.setOwner(americans(ww2v3));
    addTo(hawaii, infantry(ww2v3).create(1, americans(ww2v3)));
    final Territory zone = territory("53 Sea Zone", ww2v3);
    addTo(zone, carrier(ww2v3).create(1, japanese));
    addTo(zone, fighter(ww2v3).create(2, japanese));
    addTo(zone, unitType("battleship", ww2v3).create(1, japanese));
    addTo(zone, transport(ww2v3).create(2, japanese));
    addTo(zone, infantry(ww2v3).create(infantry, japanese));
    return ww2v3;
  }
}
