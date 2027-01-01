package games.strategy.triplea.ai.pro.util;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.OriginalOwnerTracker;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToDoubleFunction;
import org.junit.jupiter.api.Test;

class ProCasualtyUtilsTest {
  private final GameData data = TestMapGameData.BIG_WORLD_1942_V3.getGameData();
  private final GamePlayer british = data.getPlayerList().getPlayerId("British");
  private final ToDoubleFunction<Unit> cost =
      u ->
          Map.of("marine", 4, "infantry", 3, "fighter", 10, "bomber", 12)
              .get(u.getType().getName());

  private List<Unit> create(final String type, final int count) {
    return data.getUnitTypeList().getUnitTypeOrThrow(type).create(count, british);
  }

  @Test
  void losesTheCheapestAirToKeepTheLastLandUnit() {
    final Unit marine = create("marine", 1).get(0);
    final Unit fighter = create("fighter", 1).get(0);
    final List<Unit> attackers = new ArrayList<>(create("bomber", 2));
    attackers.add(fighter);
    attackers.add(marine);

    final var swap =
        ProCasualtyUtils.findKeepLandSwap(List.of(marine), attackers, attackers, Set.of(), cost);

    assertThat(swap).isPresent();
    assertThat(swap.get().apply(List.of(marine))).containsExactly(fighter);
  }

  @Test
  void keepsTheMostValuableLandUnitWhenEveryLandUnitIsHit() {
    final Unit infantry = create("infantry", 1).get(0);
    final Unit marine = create("marine", 1).get(0);
    final Unit bomber = create("bomber", 1).get(0);
    final List<Unit> attackers = List.of(infantry, marine, bomber);

    final var swap =
        ProCasualtyUtils.findKeepLandSwap(
            List.of(infantry, marine), attackers, attackers, Set.of(), cost);

    assertThat(swap.get().apply(List.of(infantry, marine))).containsExactly(infantry, bomber);
  }

  @Test
  void noSwapWhileAnotherLandUnitSurvives() {
    final List<Unit> infantry = create("infantry", 2);
    final List<Unit> attackers = new ArrayList<>(infantry);
    attackers.addAll(create("bomber", 1));

    assertThat(
            ProCasualtyUtils.findKeepLandSwap(
                List.of(infantry.get(0)), attackers, attackers, Set.of(), cost))
        .isEmpty();
  }

  @Test
  void noSwapWhenTheHitsCannotTakeAir() {
    final Unit marine = create("marine", 1).get(0);
    final List<Unit> attackers = new ArrayList<>(create("bomber", 1));
    attackers.add(marine);

    assertThat(
            ProCasualtyUtils.findKeepLandSwap(
                List.of(marine), attackers, List.of(marine), Set.of(), cost))
        .isEmpty();
  }

  @Test
  void noSwapForAnAirUnitTheseHitsOnlyDamage() {
    final Unit marine = create("marine", 1).get(0);
    final Unit bomber = create("bomber", 1).get(0);
    final List<Unit> attackers = List.of(bomber, marine);

    assertThat(
            ProCasualtyUtils.findKeepLandSwap(
                List.of(marine), attackers, attackers, Set.of(bomber), cost))
        .isEmpty();
  }

  @Test
  void aTradedTwoPuTerritoryIsWorthLessThanAFighterOverAnInfantry() {
    final double value =
        ProCasualtyUtils.captureValue(2, 0, false, 0, false, 30, false, false, false);

    assertThat(value).isLessThan(10 - 3);
  }

  @Test
  void aTradedFactoryAnAllyCanRetakeIsWorthLessThanAFighterOverAnInfantry() {
    final double value =
        ProCasualtyUtils.captureValue(2, 2, true, 0, false, 30, false, true, false);

    assertThat(value).isLessThan(10 - 3);
  }

  @Test
  void aFactoryOnlyTheOwnerCanRetakeDeniesItsPlacement() {
    final double value =
        ProCasualtyUtils.captureValue(16, 8, false, 0, false, 60, false, false, false);

    assertThat(value).isEqualTo(16 + 8 + 0.2 * 16);
  }

  @Test
  void aCapitalIsWorthItsTreasuryEvenIfRetaken() {
    final double value =
        ProCasualtyUtils.captureValue(10, 0, true, 80, true, 40, false, true, false);

    assertThat(value).isEqualTo(10 + 80 + 0.2 * (10 + 5 + (40 - 10)));
  }

  @Test
  void incomeAnAllyCollectsAfterAnEnemyMovesCountsOnlyIfHeld() {
    final double value =
        ProCasualtyUtils.captureValue(6, 0, false, 0, false, 30, false, false, true);

    assertThat(value).isEqualTo(0.2 * 6 + 0.2 * 6);
  }

  @Test
  void incomeTheCaptorCollectsCountsEvenIfRetaken() {
    final double value =
        ProCasualtyUtils.captureValue(6, 0, false, 0, false, 30, false, false, false);

    assertThat(value).isEqualTo(6 + 0.2 * 6);
  }

  @Test
  void tradedFranceThatGoesBackToGermanyIsWorthLessToItalyThanAFighterOverAnInfantry() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1942.getGameData();
    final Territory france = britishHeldFrance(ww2v3, "Germans");

    final double value =
        ProCasualtyUtils.captureValue(france, player(ww2v3, "Italians"), false, ww2v3);

    assertThat(value).isLessThan(10 - 3);
  }

  @Test
  void tradedFranceThatItalyKeepsIsWorthMoreThanAFighterOverAnInfantry() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1942.getGameData();
    final Territory france = britishHeldFrance(ww2v3, "British");

    final double value =
        ProCasualtyUtils.captureValue(france, player(ww2v3, "Italians"), false, ww2v3);

    assertThat(value).isGreaterThan(10 - 3);
  }

  @Test
  void tradedCapitalFreedForAnAllyStillCountsItsIncomeInFull() {
    final GameData ww2v3 = TestMapGameData.WW2V3_1942.getGameData();
    final Territory moscow = ww2v3.getMap().getTerritoryOrThrow("Russia");
    ww2v3.performChange(
        OriginalOwnerTracker.addOriginalOwnerChange(moscow, player(ww2v3, "Russians")));
    moscow.setOwner(player(ww2v3, "Germans"));

    final double value =
        ProCasualtyUtils.captureValue(moscow, player(ww2v3, "British"), false, ww2v3);

    assertThat(value).isGreaterThan(10 - 3);
  }

  @Test
  void tradedKwangtungThatUkPacificCollectsBeforeAnEnemyMovesIsWorthMoreThanAFighterOverAnArmour() {
    final GameData global = TestMapGameData.GLOBAL1940.getGameData();
    final Territory kwangtung = global.getMap().getTerritoryOrThrow("Kwangtung");
    global.performChange(
        OriginalOwnerTracker.addOriginalOwnerChange(kwangtung, player(global, "UK_Pacific")));
    kwangtung.setOwner(player(global, "Japanese"));
    global.getSequence().setRoundAndStep(1, "britishBattle", "Combat", player(global, "British"));

    final double value =
        ProCasualtyUtils.captureValue(kwangtung, player(global, "British"), false, global);

    assertThat(value).isGreaterThan(10 - 6);
  }

  @Test
  void incomeOfTradedWestRussiaThatAMapRuleHandsFromBritainToRussiaCountsOnlyIfHeld() {
    final GameData pactOfSteel = TestMapGameData.PACT_OF_STEEL_2.getGameData();
    final GamePlayer captor = player(pactOfSteel, "British");
    final Territory westRussia = pactOfSteel.getMap().getTerritoryOrThrow("West Russia");
    pactOfSteel.performChange(
        OriginalOwnerTracker.addOriginalOwnerChange(westRussia, player(pactOfSteel, "Germans")));
    pactOfSteel.getSequence().setRoundAndStep(1, "britishBattle", "Combat", captor);

    final double value = ProCasualtyUtils.captureValue(westRussia, captor, false, pactOfSteel);

    assertThat(value).isEqualTo(0.2 * 2 + 0.2 * 2);
  }

  private static Territory britishHeldFrance(final GameData ww2v3, final String originalOwner) {
    final Territory france = ww2v3.getMap().getTerritoryOrThrow("France");
    ww2v3.performChange(
        OriginalOwnerTracker.addOriginalOwnerChange(france, player(ww2v3, originalOwner)));
    france.setOwner(player(ww2v3, "British"));
    return france;
  }

  private static GamePlayer player(final GameData ww2v3, final String name) {
    return ww2v3.getPlayerList().getPlayerId(name);
  }
}
