package games.strategy.triplea.delegate;

import static games.strategy.triplea.delegate.GameDataTestUtil.bomber;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.move;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.triplea.delegate.battle.IBattle;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.triplea.io.IoUtils;

class MovePerformerTest {
  @Test
  void bomberArrivesWhenGameSavedDuringTheBombingQuestionIsLoaded() throws Exception {
    final GameData gameData = TestMapGameData.WW2V3_1942.getGameData();
    final Territory germany = territory("Germany", gameData);
    final Territory karelia = territory("Karelia S.S.R.", gameData);
    final List<Unit> bombers = germany.getMatches(Matches.unitIsOfType(bomber(gameData)));
    assertThat(bombers).hasSize(1);
    final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
    advanceToStep(bridge, "CombatMove");
    gameData.getMoveDelegate().setDelegateBridgeAndPlayer(bridge);
    gameData.getMoveDelegate().start();
    final AtomicReference<byte[]> save = new AtomicReference<>();
    when(bridge.getRemotePlayer().shouldBomberBomb(any()))
        .thenAnswer(
            invocation -> {
              save.set(IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, gameData)));
              return true;
            });
    move(bombers, new Route(germany, territory("5 Sea Zone", gameData), karelia));

    final GameData loaded =
        IoUtils.readFromMemory(save.get(), GameDataManager::loadGame).orElseThrow();
    final IDelegateBridge loadedBridge = newDelegateBridge(germans(loaded));
    when(loadedBridge.getRemotePlayer().shouldBomberBomb(any())).thenReturn(true);
    loaded.getMoveDelegate().setDelegateBridgeAndPlayer(loadedBridge);
    loaded.getMoveDelegate().start();

    final Unit bomber = loaded.getUnits().get(bombers.get(0).getId());
    assertThat(territory("Germany", loaded).getUnits()).doesNotContain(bomber);
    assertThat(territory("Karelia S.S.R.", loaded).getUnits()).contains(bomber);
    final IBattle raid =
        AbstractMoveDelegate.getBattleTracker(loaded)
            .getPendingBombingBattle(territory("Karelia S.S.R.", loaded));
    assertThat(raid.getAttackingUnits()).containsExactly(bomber);
  }
}
