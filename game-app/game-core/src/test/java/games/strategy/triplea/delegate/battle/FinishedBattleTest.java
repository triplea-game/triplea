package games.strategy.triplea.delegate.battle;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.battleship;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static games.strategy.triplea.delegate.MockDelegateBridge.whenGetRandom;
import static games.strategy.triplea.delegate.MockDelegateBridge.withValues;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.triplea.delegate.GameDataTestUtil;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.MoveDelegate;
import games.strategy.triplea.delegate.data.BattleRecord.BattleResultDescription;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.triplea.java.collections.CollectionUtils;

public class FinishedBattleTest extends AbstractClientSettingTestCase {
  final GameData pos2GameData = TestMapGameData.PACT_OF_STEEL_2.getGameData();
  final Territory sz2 = territory("2 Sea Zone", pos2GameData);
  final Territory sz3 = territory("3 Sea Zone", pos2GameData);
  final Territory norway = territory("Norway", pos2GameData);
  final Territory uk = territory("United Kingdom", pos2GameData);
  private final GamePlayer germans = GameDataTestUtil.germans(pos2GameData);
  private final GamePlayer british = GameDataTestUtil.british(pos2GameData);

  /**
   * Regression test for #14542: landing from an empty enemy convoy zone must not depend on the
   * {@code FinishedBattle} registered for capturing it. Verifies that {@code TRANSPORTED_BY} is
   * cleared immediately on unload.
   */
  @Test
  void testTransportedByClearedOnUnloadFromEmptyEnemyConvoy() {
    final Unit tank = moveBritishFleetToSz3AndUnloadTankInNorway(newDelegateBridge(british));

    // A FinishedBattle does not block the landing, so TRANSPORTED_BY should be cleared
    assertNull(tank.getTransportedBy());

    // sz3 is a German-owned convoy zone; moving an uncontested warship through it
    // should flip ownership to the British.
    assertEquals(british, sz3.getOwner());
  }

  /**
   * Companion to the test above: if the enemy convoy zone contains enemy units, the landing depends
   * on the resulting sea battle, so {@code TRANSPORTED_BY} must stay set until that battle is
   * resolved.
   */
  @Test
  void testTransportedByClearedAfterDependentBattle() {
    // Place a German battleship in sz3 so the British fleet moving there triggers
    // a sea battle, which the Norway landing will then depend on.
    addTo(sz3, battleship(pos2GameData).create(1, germans));

    final IDelegateBridge bridge = newDelegateBridge(british);
    final Unit tank = moveBritishFleetToSz3AndUnloadTankInNorway(bridge);

    advanceToStep(bridge, "Combat");
    BattleDelegate battleDelegate = GameDataTestUtil.battleDelegate(pos2GameData);
    battleDelegate.setDelegateBridgeAndPlayer(bridge);
    BattleDelegate.doInitialize(battleDelegate.getBattleTracker(), bridge);

    // At this stage, TRANSPORTED_BY should not have been cleared
    assertNotNull(tank.getTransportedBy());

    // Force both rounds to hit, guaranteeing the German battleship is sunk.
    whenGetRandom(bridge).thenAnswer(withValues(0)).thenAnswer(withValues(0));

    // Fight the sea battle in sz3; the Norway landing depends on its outcome.
    final IBattle seaBattle =
        battleDelegate.getBattleTracker().getPendingBattle(sz3, IBattle.BattleType.NORMAL);
    assertNotNull(seaBattle);
    seaBattle.fight(bridge);

    // Now that the dependent sea battle is resolved, TRANSPORTED_BY should be cleared.
    assertNull(tank.getTransportedBy());
  }

  @Test
  void conquestIsNotAmphibiousOnceTwoLandingsFromOneSeaZoneAreRemoved() {
    final List<Unit> tanks = armour(pos2GameData).create(2, british);
    final Route route = new Route(sz3, norway);
    final FinishedBattle conquest =
        new FinishedBattle(
            norway,
            british,
            new BattleTracker(),
            IBattle.BattleType.NORMAL,
            pos2GameData,
            BattleResultDescription.CONQUERED,
            IBattle.WhoWon.ATTACKER);
    conquest.addAttackChange(route, tanks.subList(0, 1), null);
    conquest.addAttackChange(route, tanks.subList(1, 2), null);

    conquest.removeAttack(route, tanks.subList(1, 2));
    assertThat(conquest.isAmphibious()).isTrue();
    conquest.removeAttack(route, tanks.subList(0, 1));
    assertThat(conquest.isAmphibious()).isFalse();
  }

  /**
   * Moves the British battleship into sz3, then loads the tank onto the transport, moves both into
   * sz3, and lands the tank in Norway.
   */
  private Unit moveBritishFleetToSz3AndUnloadTankInNorway(final IDelegateBridge bridge) {
    assertEquals("Germans", sz3.getOwner().getName());
    // Clear all units in Norway since we just want to land uncontested there.
    norway.getUnitCollection().clear();

    Unit britishBattleship = getSingleUnit(sz2, battleship(pos2GameData));
    Unit transport = getSingleUnit(sz2, transport(pos2GameData));
    final Unit tank = getSingleUnit(uk, armour(pos2GameData));

    advanceToStep(bridge, "CombatMove");
    MoveDelegate moveDelegate = GameDataTestUtil.moveDelegate(pos2GameData);
    moveDelegate.setDelegateBridgeAndPlayer(bridge);
    moveDelegate.start();
    // First, move the battleship to sz3.
    GameDataTestUtil.move(List.of(britishBattleship), new Route(sz2, sz3));
    // Then, load a transport and land a tank in Norway.
    GameDataTestUtil.load(List.of(tank), new Route(uk, sz2));
    GameDataTestUtil.move(List.of(transport, tank), new Route(sz2, sz3));
    GameDataTestUtil.move(List.of(tank), new Route(sz3, norway));
    moveDelegate.end();
    return tank;
  }

  private static Unit getSingleUnit(final Territory territory, final UnitType type) {
    final Collection<Unit> units =
        CollectionUtils.getMatches(territory.getUnits(), Matches.unitIsOfType(type));
    assertEquals(1, units.size());
    return CollectionUtils.getAny(units);
  }
}
