package games.strategy.triplea.ai.pro;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.americans;
import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.carrier;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.japanese;
import static games.strategy.triplea.delegate.GameDataTestUtil.makeGameLowLuck;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.sonatype.goodies.prefs.memory.MemoryPreferences;

class ProPlaneLandingsTest {
  private final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();

  @Test
  void fightersCanReturnToACarrierThatStaysBehind() {
    assertThat(canFightersLandWithoutTheCarrier("60 Sea Zone")).isTrue();
  }

  @Test
  void fightersFromElsewhereNeedTheCarrierWhereNoLandIsInReach() {
    assertThat(canFightersLandWithoutTheCarrier("Hawaiian Islands")).isFalse();
  }

  @Test
  void alliesWhoMoveBeforeTheEnemyDontProtectPlanesInLandThatFalls() {
    assertThat(lossOfFightersLandingInWesternCanada(8)).isGreaterThan(10);
  }

  @Test
  void alliesWhoMoveBeforeTheEnemyProtectPlanesInLandThatTheyHold() {
    assertThat(lossOfFightersLandingInWesternCanada(12)).isZero();
  }

  /// Two American fighters attack 62 Sea Zone and can only land in Western Canada. The British
  /// there move before the Japanese, who can land six infantry and six tanks.
  private static double lossOfFightersLandingInWesternCanada(final int britishInfantry) {
    final GameData lhtr = TestMapGameData.LHTR.getGameData();
    makeGameLowLuck(lhtr);
    final GamePlayer americans = americans(lhtr);
    final GamePlayer japanese = japanese(lhtr);
    final Territory westernCanada = territory("Western Canada", lhtr);
    for (final Territory t : lhtr.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (!t.isWater() && !t.getOwner().isNull()) {
        t.setOwner(t.equals(westernCanada) ? americans : japanese);
      }
    }
    final List<Unit> fighters = fighter(lhtr).create(2, americans);
    addTo(westernCanada, fighters);
    addTo(westernCanada, infantry(lhtr).create(britishInfantry, british(lhtr)));
    addTo(territory("Japan", lhtr), infantry(lhtr).create(6, japanese));
    addTo(territory("Japan", lhtr), armour(lhtr).create(6, japanese));
    addTo(territory("60 Sea Zone", lhtr), transport(lhtr).create(6, japanese));
    lhtr.getSequence().setRoundAndStep(1, "Combat Move", americans);
    final Territory battle = territory("62 Sea Zone", lhtr);
    ClientSetting.setPreferences(new MemoryPreferences());
    final ProAi ai = new ProAi("Americans", "Hard Beta (AI)", true);
    final ProData proData = new ProData(true);
    try {
      ai.prepareData(lhtr);
      proData.initializeSimulation(null, lhtr, americans);
      return new ProPlaneLandings(ai.getCalc(), proData, List.of(battle))
          .findLoss(fighters, battle, fighters);
    } finally {
      ai.stopGame();
    }
  }

  /// Two fighters and a carrier in 60 Sea Zone attack 59 Sea Zone. Japan holds only Hawaii, three
  /// zones away.
  private boolean canFightersLandWithoutTheCarrier(final String fightersFrom) {
    for (final Territory t : ww2v3.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
      if (!t.isWater()) {
        t.setOwner(ww2v3.getPlayerList().getNullPlayer());
      }
    }
    territory("Hawaiian Islands", ww2v3).setOwner(japanese(ww2v3));
    final List<Unit> fighters = fighter(ww2v3).create(2, japanese(ww2v3));
    final List<Unit> carriers = carrier(ww2v3).create(1, japanese(ww2v3));
    addTo(territory(fightersFrom, ww2v3), fighters);
    addTo(territory("60 Sea Zone", ww2v3), carriers);
    final Territory battle = territory("59 Sea Zone", ww2v3);
    ClientSetting.setPreferences(new MemoryPreferences());
    final ProAi ai = new ProAi("Japanese", "Hard Beta (AI)", true);
    final ProData proData = new ProData(true);
    try {
      ai.prepareData(ww2v3);
      proData.initializeSimulation(null, ww2v3, japanese(ww2v3));
      final ProPlaneLandings landings =
          new ProPlaneLandings(ai.getCalc(), proData, List.of(battle));
      final List<Unit> all = new ArrayList<>(fighters);
      all.addAll(carriers);
      assertThat(landings.canAllLand(all, battle, all)).isTrue();
      return landings.canAllLand(fighters, battle, fighters);
    } finally {
      ai.stopGame();
    }
  }
}
