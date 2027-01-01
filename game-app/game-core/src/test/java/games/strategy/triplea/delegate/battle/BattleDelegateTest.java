package games.strategy.triplea.delegate.battle;

import static games.strategy.triplea.Constants.SHORE_BOMBARD_PER_GROUND_UNIT_RESTRICTED;
import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.battleDelegate;
import static games.strategy.triplea.delegate.GameDataTestUtil.battleship;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.move;
import static games.strategy.triplea.delegate.GameDataTestUtil.moveDelegate;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.player.Player;
import games.strategy.triplea.ai.pro.ProAi;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.triplea.io.IoUtils;

class BattleDelegateTest extends AbstractClientSettingTestCase {
  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final GamePlayer germans = germans(gameData);
  private final Territory seaZone4 = territory("4 Sea Zone", gameData);
  private final Territory seaZone5 = territory("5 Sea Zone", gameData);
  private final Territory archangel = territory("Archangel", gameData);
  private final Territory karelia = territory("Karelia S.S.R.", gameData);
  private final IDelegateBridge bridge = newDelegateBridge(germans);

  @BeforeEach
  void startCombatMove() {
    removeFrom(seaZone4, List.copyOf(seaZone4.getUnits()));
    removeFrom(seaZone5, List.copyOf(seaZone5.getUnits()));
    advanceToStep(bridge, "CombatMove");
    moveDelegate(gameData).setDelegateBridgeAndPlayer(bridge);
    moveDelegate(gameData).start();
  }

  private void landInfantry(final Territory seaZone, final Territory landing) {
    final Unit transport = transport(gameData).create(1, germans).get(0);
    final Unit infantry = infantry(gameData).create(1, germans).get(0);
    infantry.setTransportedBy(transport);
    addTo(seaZone, List.of(transport, infantry));
    move(List.of(infantry), new Route(seaZone, landing));
  }

  private static void startBattles(final IDelegateBridge bridge) {
    final BattleDelegate battleDelegate = battleDelegate(bridge.getData());
    battleDelegate.setDelegateBridgeAndPlayer(bridge);
    battleDelegate.start();
  }

  private static Collection<Unit> bombardingUnits(
      final Territory landing, final GameData gameData) {
    return battleDelegate(gameData)
        .getBattleTracker()
        .getPendingBattle(landing, BattleType.NORMAL)
        .getBombardingUnits();
  }

  @Test
  void shipsBombardOnceWhenGameSavedAtTheSecondBombardmentQuestionIsLoaded() throws Exception {
    addTo(seaZone4, battleship(gameData).create(1, germans));
    landInfantry(seaZone4, archangel);
    addTo(seaZone5, battleship(gameData).create(1, germans));
    landInfantry(seaZone5, karelia);
    moveDelegate(gameData).end();
    final AtomicInteger questions = new AtomicInteger();
    final AtomicReference<byte[]> save = new AtomicReference<>();
    when(bridge.getRemotePlayer().selectShoreBombard(any()))
        .thenAnswer(
            invocation -> {
              if (questions.incrementAndGet() == 2) {
                save.set(IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, gameData)));
              }
              return true;
            });
    startBattles(bridge);

    final GameData loaded =
        IoUtils.readFromMemory(save.get(), GameDataManager::loadGame).orElseThrow();
    final IDelegateBridge bridgeAfterLoading = newDelegateBridge(germans(loaded));
    when(bridgeAfterLoading.getRemotePlayer().selectShoreBombard(any())).thenReturn(true);
    startBattles(bridgeAfterLoading);

    assertThat(bombardingUnits(archangel, loaded)).hasSize(1);
    assertThat(bombardingUnits(karelia, loaded)).hasSize(1);
  }

  @Test
  void landingWithAsManyShipsAsLandedUnitsIsNotOfferedToTheNextShip() {
    gameData.getProperties().set(SHORE_BOMBARD_PER_GROUND_UNIT_RESTRICTED, true);
    addTo(seaZone4, battleship(gameData).create(3, germans));
    landInfantry(seaZone4, archangel);
    landInfantry(seaZone4, karelia);
    moveDelegate(gameData).end();
    final Player player = bridge.getRemotePlayer();
    when(player.selectShoreBombard(seaZone4)).thenReturn(true);
    final List<Collection<Territory>> offered = new ArrayList<>();
    when(player.selectBombardingTerritory(any(), any(), any(), anyBoolean()))
        .thenAnswer(
            invocation -> {
              final Collection<Territory> landings = invocation.getArgument(2);
              offered.add(landings);
              return landings.contains(archangel) ? archangel : karelia;
            });

    startBattles(bridge);

    assertThat(offered).hasSize(2);
    assertThat(offered.get(0)).containsExactlyInAnyOrder(archangel, karelia);
    assertThat(offered.get(1)).containsExactly(karelia);
    assertThat(bombardingUnits(archangel, gameData)).hasSize(1);
    assertThat(bombardingUnits(karelia, gameData)).hasSize(1);
  }

  @Test
  void hardBetaAiSpreadsItsShipsOverTheLandings() {
    addTo(seaZone4, battleship(gameData).create(3, germans));
    landInfantry(seaZone4, archangel);
    landInfantry(seaZone4, karelia);
    moveDelegate(gameData).end();
    removeFrom(archangel, List.copyOf(archangel.getMatches(Matches.enemyUnit(germans))));
    removeFrom(karelia, List.copyOf(karelia.getMatches(Matches.enemyUnit(germans))));
    addTo(archangel, infantry(gameData).create(3, russians(gameData)));
    addTo(karelia, infantry(gameData).create(2, russians(gameData)));
    final Player ai = new ProAi("ai", "ai", true);
    when(bridge.getRemotePlayer(germans)).thenReturn(ai);

    startBattles(bridge);

    assertThat(bombardingUnits(archangel, gameData)).hasSize(2);
    assertThat(bombardingUnits(karelia, gameData)).hasSize(1);
  }
}
