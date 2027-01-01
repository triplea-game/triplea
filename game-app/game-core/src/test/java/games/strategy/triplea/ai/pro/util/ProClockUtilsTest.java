package games.strategy.triplea.ai.pro.util;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.triplea.Constants;
import games.strategy.triplea.delegate.AbstractMoveDelegate;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProClockUtilsTest {
  private final GameData data = TestMapGameData.REVISED.getGameData();
  private final Territory russia = territory("Russia", data);

  private void emptyRussiaAndMassGermanArmourNextToIt() {
    removeFrom(russia, russia.getMatches(Matches.unitIsNotInfrastructure()));
    addTo(territory("West Russia", data), armour(data).create(50, germans(data)));
  }

  @Test
  void clockIsOneRoundForAnOverwhelmingArmyNextToAnEmptyCapital() {
    emptyRussiaAndMassGermanArmourNextToIt();

    assertThat(ProClockUtils.timeToKill(data, List.of(germans(data)), russia, false, 10))
        .isEqualTo(1);
  }

  @Test
  void clockIsLongerOnTheStartingBoard() {
    assertThat(ProClockUtils.timeToKill(data, List.of(germans(data)), russia, false, 10))
        .isGreaterThan(1);
  }

  @Test
  void eachDefenderAtTheCapitalCutsTheDeficitByTwiceItsHitPointsPlusDefence() {
    emptyRussiaAndMassGermanArmourNextToIt();
    final double before = ProClockUtils.defenceDeficit(data, List.of(germans(data)), russia, 2);

    addTo(russia, infantry(data).create(1, russians(data)));

    // Revised infantry: 1 hit point, defence 2
    assertThat(ProClockUtils.defenceDeficit(data, List.of(germans(data)), russia, 2))
        .isCloseTo(before - 4, within(1e-9));
  }

  @Test
  void attackersBuyNoMoreThanTheirFactoriesCanPlace() {
    addTo(russia, infantry(data).create(50, russians(data)));
    giveGermansPus(10_000);

    // Germany and Southern Europe place 16 units a turn, far too few to beat 50 infantry
    assertThat(ProClockUtils.timeToKill(data, List.of(germans(data)), russia, true, 4))
        .isEqualTo(ProClockUtils.NONE);
  }

  @Test
  void pusAboveTheFactoryLimitAreSpentOnLaterTurns() {
    leaveOnlyGermanCaucasusFactoryAndRussianInfantry(8);
    giveGermansPus(100);

    // Caucasus places 4 tanks a turn; its income alone doesn't buy one
    assertThat(ProClockUtils.timeToKill(data, List.of(germans(data)), russia, true, 3))
        .isEqualTo(2);
  }

  @Test
  void factoryConqueredThisTurnPlacesNothingUntilNextTurn() {
    leaveOnlyGermanCaucasusFactoryAndRussianInfantry(1);
    giveGermansPus(100);
    assertThat(ProClockUtils.timeToKill(data, List.of(germans(data)), russia, true, 3))
        .isEqualTo(1);

    AbstractMoveDelegate.getBattleTracker(data).getConquered().add(territory("Caucasus", data));

    assertThat(ProClockUtils.timeToKill(data, List.of(germans(data)), russia, true, 3))
        .isEqualTo(2);
  }

  private void leaveOnlyGermanCaucasusFactoryAndRussianInfantry(final int infantryInRussia) {
    final Territory caucasus = territory("Caucasus", data);
    for (final Territory t : data.getMap().getTerritories()) {
      removeFrom(
          t, t.getMatches(t.equals(caucasus) ? Matches.unitIsNotInfrastructure() : unit -> true));
      if (t.isOwnedBy(germans(data))) {
        t.setOwner(russians(data));
      }
    }
    caucasus.setOwner(germans(data));
    caucasus.getUnits().forEach(unit -> unit.setOwner(germans(data)));
    addTo(russia, infantry(data).create(infantryInRussia, russians(data)));
  }

  private void giveGermansPus(final int pus) {
    germans(data)
        .getResources()
        .addResource(data.getResourceList().getResourceOrThrow(Constants.PUS), pus);
  }
}
