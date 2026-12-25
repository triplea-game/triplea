package games.strategy.triplea.ai.pro;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.player.PlayerBridge;
import games.strategy.triplea.ai.pro.AbstractProAi.LandingAssessment;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.sonatype.goodies.prefs.memory.MemoryPreferences;

class AbstractProAiAirLandingTest {
  private final GameData gameData = TestMapGameData.LHTR.getGameData();
  private final Territory unitedKingdom = territory("United Kingdom", gameData);
  private final Territory germany = territory("Germany", gameData);
  private final Territory westernEurope = territory("Western Europe", gameData);

  private Territory choose(final Map<Territory, LandingAssessment> assessments) {
    return AbstractProAi.chooseAirLanding(List.copyOf(assessments.keySet()), assessments::get);
  }

  @Test
  void prefersTheTerritoryLeastLikelyToBeLost() {
    final var chosen =
        choose(
            Map.of(
                germany, new LandingAssessment(20, 20, 50),
                unitedKingdom, new LandingAssessment(0, 0, 5)));

    assertThat(chosen).isEqualTo(unitedKingdom);
  }

  @Test
  void breaksSafetyTiesWithTheMostAlliedGround() {
    final var chosen =
        choose(
            Map.of(
                germany, new LandingAssessment(0, 0, 5),
                unitedKingdom, new LandingAssessment(0, 0, 50)));

    assertThat(chosen).isEqualTo(unitedKingdom);
  }

  @Test
  void landsWhereTheAirIsTheDecidingFactorInTheDefense() {
    final var chosen =
        choose(
            Map.of(
                unitedKingdom, new LandingAssessment(0, 0, 50),
                germany, new LandingAssessment(80, 30, 5)));

    assertThat(chosen).isEqualTo(germany);
  }

  @Test
  void skipsTerritoriesTheAirCannotSave() {
    final var chosen =
        choose(
            Map.of(
                unitedKingdom, new LandingAssessment(0, 0, 50),
                germany, new LandingAssessment(95, 80, 5)));

    assertThat(chosen).isEqualTo(unitedKingdom);
  }

  @Test
  void skipsTerritoriesThatHoldWithoutTheAir() {
    final var chosen =
        choose(
            Map.of(
                unitedKingdom, new LandingAssessment(0, 0, 50),
                germany, new LandingAssessment(10, 5, 5)));

    assertThat(chosen).isEqualTo(unitedKingdom);
  }

  @Test
  void picksTheMostSecureOfSeveralTerritoriesTheAirCouldSave() {
    final var chosen =
        choose(
            Map.of(
                germany, new LandingAssessment(70, 40, 5),
                westernEurope, new LandingAssessment(90, 20, 5),
                unitedKingdom, new LandingAssessment(0, 0, 50)));

    assertThat(chosen).isEqualTo(westernEurope);
  }

  @Test
  void avoidsATerritoryOnlyALandingFromTheSeaCanTake() {
    for (final Territory t : gameData.getMap().getTerritories()) {
      removeFrom(t, t.getMatches(Matches.unitIsNotInfrastructure()));
    }
    final Territory gibraltar = territory("Gibraltar", gameData);
    final Territory seaZone = territory("7 Sea Zone", gameData);
    addTo(unitedKingdom, infantry(gameData).create(2, british(gameData)));
    addTo(gibraltar, infantry(gameData).create(1, british(gameData)));
    addTo(seaZone, fighter(gameData).create(1, british(gameData)));
    addTo(westernEurope, armour(gameData).create(8, germans(gameData)));
    addTo(territory("6 Sea Zone", gameData), transport(gameData).create(8, germans(gameData)));
    final PlayerBridge playerBridge = mock(PlayerBridge.class);
    when(playerBridge.getGameData()).thenReturn(gameData);
    ClientSetting.setPreferences(new MemoryPreferences());
    final ProAi ai = new ProAi("Test Name", "Test Player Label");
    ai.initialize(playerBridge, british(gameData));

    final Territory chosen;
    try {
      chosen =
          ai.selectTerritoryForAirToLand(
              List.of(unitedKingdom, gibraltar), seaZone, "Select territory for air units to land");
    } finally {
      ai.stopGame();
    }

    assertThat(chosen).isEqualTo(gibraltar);
  }
}
