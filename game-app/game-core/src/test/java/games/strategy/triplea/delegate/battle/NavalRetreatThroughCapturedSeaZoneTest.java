package games.strategy.triplea.delegate.battle;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.destroyer;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.italians;
import static games.strategy.triplea.delegate.GameDataTestUtil.move;
import static games.strategy.triplea.delegate.GameDataTestUtil.moveDelegate;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.triplea.delegate.AbstractMoveDelegate;
import games.strategy.triplea.delegate.MoveDelegate;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Reproduces https://github.com/triplea-game/triplea/issues/14983: a fleet that sails through an
 * empty enemy-owned blockade zone on its way to a naval battle cannot retreat back through it.
 */
class NavalRetreatThroughCapturedSeaZoneTest {
  private final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
  private final Territory sz92 = territory("92 Sea Zone", gameData);
  private final Territory sz93 = territory("93 Sea Zone", gameData);
  private final Territory sz95 = territory("95 Sea Zone", gameData);
  private IDelegateBridge bridge;

  @BeforeEach
  void setUp() {
    // SZ 93 is a blockade zone; clearing the French ships leaves it empty, like in the issue's save
    removeFrom(sz93, sz93.getUnits());
    bridge = newDelegateBridge(british(gameData));
  }

  @Test
  void fleetCanRetreatThroughUnownedBlockadeZone() {
    final MustFightBattle battle = attackSz95ThroughSz93();

    assertThat(battle.getAttackerRetreatTerritories()).containsExactly(sz93);
  }

  @Test
  void fleetCanRetreatThroughEnemyOwnedBlockadeZone() {
    // in the issue's game Italy took SZ 93 from Neutral after winning a naval battle there
    gameData.performChange(ChangeFactory.changeOwner(sz93, italians(gameData)));

    final MustFightBattle battle = attackSz95ThroughSz93();

    assertThat(sz93.getOwner())
        .as("passing through the empty enemy zone captured it")
        .isEqualTo(british(gameData));
    assertThat(battle.getAttackerRetreatTerritories())
        .as("the empty sea zone the fleet sailed through must still be a retreat option")
        .containsExactly(sz93);
  }

  @Test
  void fleetCannotRetreatIntoCapturedConvoyZoneWithIncome() {
    final GameData data = TestMapGameData.PACT_OF_STEEL_2.getGameData();
    final Territory sz2 = territory("2 Sea Zone", data);
    final Territory sz3 = territory("3 Sea Zone", data);
    final Territory sz6 = territory("6 Sea Zone", data);
    removeFrom(sz2, sz2.getUnits());
    removeFrom(sz3, sz3.getUnits());
    removeFrom(sz6, sz6.getUnits());
    addTo(sz6, destroyer(data).create(1, germans(data)));
    final List<Unit> fleet = destroyer(data).create(2, british(data));
    addTo(sz2, fleet);

    final IDelegateBridge delegateBridge = newDelegateBridge(british(data));
    advanceToStep(delegateBridge, "britishCombatMove");
    final MoveDelegate moveDelegate = moveDelegate(data);
    moveDelegate.setDelegateBridgeAndPlayer(delegateBridge);
    moveDelegate.start();
    move(fleet, new Route(sz2, sz3, sz6));
    moveDelegate.end();
    advanceToStep(delegateBridge, "britishBattle");
    final BattleTracker battleTracker = AbstractMoveDelegate.getBattleTracker(data);
    BattleDelegate.doInitialize(battleTracker, delegateBridge);
    final MustFightBattle battle = (MustFightBattle) battleTracker.getPendingNonBombingBattle(sz6);

    assertThat(sz3.getOwner()).isEqualTo(british(data));
    assertThat(battle.getAttackerRetreatTerritories()).isEmpty();
  }

  private MustFightBattle attackSz95ThroughSz93() {
    final List<Unit> fleet = destroyer(gameData).create(2, british(gameData));
    addTo(sz92, fleet);

    advanceToStep(bridge, "britishCombatMove");
    final MoveDelegate moveDelegate = moveDelegate(gameData);
    moveDelegate.setDelegateBridgeAndPlayer(bridge);
    moveDelegate.start();
    move(fleet, new Route(sz92, sz93, sz95));
    moveDelegate.end();

    // the battle phase's setup, without auto-fighting the only battle
    advanceToStep(bridge, "britishBattle");
    final BattleTracker battleTracker = AbstractMoveDelegate.getBattleTracker(gameData);
    BattleDelegate.doInitialize(battleTracker, bridge);

    return (MustFightBattle) battleTracker.getPendingNonBombingBattle(sz95);
  }
}
