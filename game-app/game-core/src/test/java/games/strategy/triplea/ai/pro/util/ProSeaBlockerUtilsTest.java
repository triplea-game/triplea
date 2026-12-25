package games.strategy.triplea.ai.pro.util;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class ProSeaBlockerUtilsTest {

  @Test
  void blockingTheOnlyExitCutsTheTransportRouteToTheTarget() {
    final GameData data = TestMapGameData.WW2V3_1941.getGameData();
    final Territory baltic = territory("5 Sea Zone", data);
    final Territory northSea = territory("6 Sea Zone", data);
    final Territory unitedKingdom = territory("United Kingdom", data);
    removeFrom(northSea, northSea.getUnits());

    final Map<Unit, Territory> balticTransports =
        ProSeaBlockerUtils.findEnemyTransportsWithCargo(data, british(data)).entrySet().stream()
            .filter(e -> e.getValue().equals(baltic))
            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));

    assertThat(balticTransports).hasSize(1);
    assertThat(ProSeaBlockerUtils.canUnloadAt(data, balticTransports, unitedKingdom, Set.of()))
        .isTrue();
    assertThat(
            ProSeaBlockerUtils.canUnloadAt(data, balticTransports, unitedKingdom, Set.of(northSea)))
        .isFalse();
  }

  @Test
  void aPlaneCanAttackZonesWithinItsMovementUnlessItsTerritoryIsAttacked() {
    final GameData data = TestMapGameData.WW2V3_1941.getGameData();
    for (final Territory t : data.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
    }
    final Territory germany = territory("Germany", data);
    addTo(germany, fighter(data).create(1, germans(data)));
    final int movement = 4;

    for (final Territory zone : data.getMap().getTerritories()) {
      if (zone.isWater()) {
        assertThat(ProSeaBlockerUtils.enemyCanAttack(british(data), zone, Set.of()))
            .as(zone.getName())
            .isEqualTo(data.getMap().getDistance(germany, zone) <= movement);
        assertThat(ProSeaBlockerUtils.enemyCanAttack(british(data), zone, Set.of(germany)))
            .as(zone.getName())
            .isFalse();
      }
    }
  }
}
