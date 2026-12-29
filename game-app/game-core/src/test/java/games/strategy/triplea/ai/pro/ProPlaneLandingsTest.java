package games.strategy.triplea.ai.pro;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.carrier;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.japanese;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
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
