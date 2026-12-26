package games.strategy.triplea.delegate.battle;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.germany;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.unitType;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static games.strategy.triplea.delegate.MockDelegateBridge.whenGetRandom;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.triplea.delegate.AbstractMoveDelegate;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * In Total World War, AA guns can hit bombers but no rockets, and fighters rockets but no bombers.
 */
class BombingRaidAaTargetsTest extends AbstractClientSettingTestCase {
  private final GameData gameData = TestMapGameData.TWW.getGameData();
  private final GamePlayer germany = germany(gameData);
  private final Territory cairo = territory("Cairo", gameData);
  private final IDelegateBridge bridge = newDelegateBridge(germany);

  private Unit addUnit(final String type, final GamePlayer owner) {
    final Unit unit = unitType(type, gameData).create(1, owner).get(0);
    addTo(cairo, List.of(unit));
    return unit;
  }

  @Test
  void aaGunFiresAtTheBomberAndFighterAtTheRocket() {
    final GamePlayer egypt = cairo.getOwner();
    removeFrom(cairo, List.copyOf(cairo.getUnits()));
    final Unit factory = addUnit("britishFactory", egypt);
    addUnit("britishAntiAirGun", egypt);
    addUnit("britishFighter", egypt);
    final Unit bomber = addUnit("germanStrategicBomber", germany);
    final Unit rocket = addUnit("germanRocket", germany);
    advanceToStep(bridge, "germanyBattle");
    final BattleTracker tracker = AbstractMoveDelegate.getBattleTracker(gameData);
    tracker.addBattle(
        new Route(territory("Berlin", gameData), cairo),
        List.of(bomber, rocket),
        true,
        germany,
        bridge,
        null,
        List.of(),
        Map.of(factory, Set.of(bomber, rocket)),
        true);
    whenGetRandom(bridge).thenAnswer(everyDieHits -> new int[everyDieHits.<Integer>getArgument(1)]);

    tracker.getPendingBattle(cairo, BattleType.BOMBING_RAID).fight(bridge);

    assertThat(cairo.getUnits()).doesNotContain(bomber, rocket);
    assertThat(factory.getUnitDamage()).as("both were shot down before they could bomb").isZero();
  }
}
