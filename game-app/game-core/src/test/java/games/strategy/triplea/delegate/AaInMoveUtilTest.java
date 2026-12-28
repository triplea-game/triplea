package games.strategy.triplea.delegate;

import static games.strategy.triplea.delegate.GameDataTestUtil.aaGun;
import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.bomber;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.move;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.setSelectAaCasualties;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static games.strategy.triplea.delegate.MockDelegateBridge.whenGetRandom;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.player.Player;
import games.strategy.triplea.delegate.data.CasualtyDetails;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.OngoingStubbing;
import org.triplea.io.IoUtils;
import org.triplea.java.collections.CollectionUtils;

class AaInMoveUtilTest {
  /** Two bombers and a fighter fly over an AA gun, which hits one of them. */
  @Test
  void aaDoesNotFireAgainWhenGameSavedDuringCasualtySelectionIsLoaded() throws Exception {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    setSelectAaCasualties(gameData, true);
    final Territory karelia = territory("Karelia S.S.R.", gameData);
    final Territory westRussia = territory("West Russia", gameData);
    final List<Unit> planes = bomber(gameData).create(2, russians(gameData));
    planes.addAll(fighter(gameData).create(1, russians(gameData)));
    addTo(karelia, planes);
    addTo(westRussia, aaGun(gameData).create(1, germans(gameData)));
    final IDelegateBridge bridge = newDelegateBridge(russians(gameData));
    advanceToStep(bridge, "CombatMove");
    whenGetRandom(bridge).thenReturn(new int[] {0, 5, 5});
    when(bridge.getRemotePlayer().confirmMoveInFaceOfAa(any())).thenReturn(true);
    final AtomicReference<byte[]> save = new AtomicReference<>();
    whenSelectCasualties(bridge.getRemotePlayer())
        .thenAnswer(
            invocation -> {
              save.set(IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, gameData)));
              return pickOne(invocation.getArgument(0));
            });
    gameData.getMoveDelegate().setDelegateBridgeAndPlayer(bridge);
    gameData.getMoveDelegate().start();
    move(planes, new Route(karelia, westRussia, territory("Caucasus", gameData)));

    final GameData loaded =
        IoUtils.readFromMemory(save.get(), GameDataManager::loadGame).orElseThrow();
    final IDelegateBridge loadedBridge = newDelegateBridge(russians(loaded));
    whenGetRandom(loadedBridge).thenReturn(new int[] {0, 5});
    whenSelectCasualties(loadedBridge.getRemotePlayer())
        .thenAnswer(invocation -> pickOne(invocation.getArgument(0)));
    loaded.getMoveDelegate().setDelegateBridgeAndPlayer(loadedBridge);
    loaded.getMoveDelegate().start();

    assertThat(planesThatArrived(planes, gameData)).hasSize(2);
    assertThat(planesThatArrived(planes, loaded)).hasSize(2);
  }

  private static OngoingStubbing<CasualtyDetails> whenSelectCasualties(final Player player) {
    return when(
        player.selectCasualties(
            any(),
            any(),
            anyInt(),
            any(),
            any(),
            any(),
            any(),
            any(),
            anyBoolean(),
            any(),
            any(),
            any(),
            any(),
            anyBoolean()));
  }

  private static CasualtyDetails pickOne(final Collection<Unit> units) {
    return new CasualtyDetails(List.of(CollectionUtils.getAny(units)), List.of(), false);
  }

  private static List<Unit> planesThatArrived(final List<Unit> planes, final GameData gameData) {
    return territory("Caucasus", gameData).getMatches(planes::contains);
  }
}
