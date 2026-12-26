package games.strategy.triplea.delegate;

import static games.strategy.triplea.Constants.ALL_ROCKETS_ATTACK;
import static games.strategy.triplea.Constants.PUS;
import static games.strategy.triplea.Constants.TARGET_ROCKETS_SEQUENTIALLY_AND_AFTER_SBR;
import static games.strategy.triplea.Constants.WW2V2;
import static games.strategy.triplea.delegate.GameDataTestUtil.aaGun;
import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.battleDelegate;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.factory;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.moveDelegate;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static games.strategy.triplea.delegate.MockDelegateBridge.whenGetRandom;
import static games.strategy.triplea.delegate.MockDelegateBridge.withDiceValues;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.player.Player;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.delegate.battle.BattleDelegate;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Collection;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.triplea.io.IoUtils;

/** Germans with an AA gun in range of the United Kingdom fire rockets at it. */
class RocketsFireHelperTest {

  private static void giveRocketsTo(final GamePlayer player, final IDelegateBridge bridge) {
    TechTracker.addAdvance(
        player,
        bridge,
        TechAdvance.findAdvance(
            TechAdvance.TECH_PROPERTY_ROCKETS, player.getData().getTechnologyFrontier(), player));
  }

  private static void fireRockets(final IDelegateBridge bridge) {
    RocketsFireHelper.setUpRockets(bridge).fireRockets(bridge);
  }

  /** World War II Revised: the target's owner loses PUs, up to the value of the territory. */
  @Nested
  class CostingPus extends AbstractClientSettingTestCase {
    private final GameData gameData = TestMapGameData.REVISED.getGameData();
    private final GamePlayer germans = germans(gameData);
    private final GamePlayer british = british(gameData);
    private final Territory westernEurope = territory("Western Europe", gameData);
    private final Territory unitedKingdom = territory("United Kingdom", gameData);
    private final IDelegateBridge bridge = newDelegateBridge(germans);
    private final Player remotePlayer = bridge.getRemotePlayer();

    CostingPus() {
      advanceToStep(bridge, "germanBattle");
    }

    private void targetTheUnitedKingdom() {
      when(remotePlayer.whereShouldRocketsAttack(any(), eq(westernEurope)))
          .thenReturn(unitedKingdom);
    }

    private int britishPus() {
      return british.getResources().getQuantity(PUS);
    }

    @Test
    void targetLosesAsManyPusAsTheRoll() {
      giveRocketsTo(germans, bridge);
      targetTheUnitedKingdom();
      whenGetRandom(bridge).thenAnswer(withDiceValues(4));
      final int pusBefore = britishPus();

      fireRockets(bridge);

      assertThat(britishPus()).isEqualTo(pusBefore - 4);
    }

    @Test
    void lossIsLimitedToTheValueOfTheTerritory() throws Exception {
      TerritoryAttachment.get(unitedKingdom)
          .orElseThrow()
          .getPropertyOrThrow("production")
          .setValue(2);
      giveRocketsTo(germans, bridge);
      targetTheUnitedKingdom();
      whenGetRandom(bridge).thenAnswer(withDiceValues(6));
      final int pusBefore = britishPus();

      fireRockets(bridge);

      assertThat(britishPus()).isEqualTo(pusBefore - 2);
    }

    @Test
    void targetCannotLoseMorePusThanItHas() {
      gameData.performChange(
          ChangeFactory.changeResourcesChange(
              british, gameData.getResourceList().getResourceOrThrow(PUS), 3 - britishPus()));
      giveRocketsTo(germans, bridge);
      targetTheUnitedKingdom();
      whenGetRandom(bridge).thenAnswer(withDiceValues(5));

      fireRockets(bridge);

      assertThat(britishPus()).isZero();
    }

    @Test
    void playerMayChooseNotToFire() {
      giveRocketsTo(germans, bridge);
      when(remotePlayer.whereShouldRocketsAttack(any(), any())).thenReturn(null);

      fireRockets(bridge);

      verify(remotePlayer).whereShouldRocketsAttack(any(), eq(westernEurope));
      verify(bridge, never()).getRandom(anyInt(), anyInt(), any(), any(), anyString());
    }

    @Test
    void playerWithoutTheTechnologyIsNotAskedForATarget() {
      fireRockets(bridge);

      verify(remotePlayer, never()).whereShouldRocketsAttack(any(), any());
    }

    @Test
    void onlyEnemyFactoriesWithinThreeTerritoriesAreTargets() {
      giveRocketsTo(germans, bridge);

      assertThat(RocketsFireHelper.getTargetsWithinRange(westernEurope, gameData, germans))
          .contains(unitedKingdom)
          .doesNotContain(
              territory("Germany", gameData),
              territory("Russia", gameData),
              territory("Eastern United States", gameData));
    }
  }

  /** A game that is saved while the player reads about the damage goes on after that rocket. */
  @Nested
  class SavedAtTheDamageMessage extends AbstractClientSettingTestCase {
    private final AtomicReference<byte[]> save = new AtomicReference<>();

    private IDelegateBridge newBridge(final GameData gameData, final int diceValue) {
      final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
      final Player remotePlayer = bridge.getRemotePlayer();
      whenGetRandom(bridge).thenAnswer(withDiceValues(diceValue));
      doAnswer(
              invocation -> {
                if (save.get() == null) {
                  save.set(IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, gameData)));
                }
                return null;
              })
          .when(remotePlayer)
          .reportMessage(anyString(), anyString());
      return bridge;
    }

    private GameData loadSave() throws Exception {
      return IoUtils.readFromMemory(save.get(), GameDataManager::loadGame).orElseThrow();
    }

    /** Rockets in Germany fire at the United Kingdom, and those in Poland at Karelia. */
    private void fightBattles(final GameData gameData) {
      final IDelegateBridge bridge = newBridge(gameData, 1);
      final Player remotePlayer = bridge.getRemotePlayer();
      when(remotePlayer.whereShouldRocketsAttack(any(), eq(territory("Germany", gameData))))
          .thenReturn(territory("United Kingdom", gameData));
      when(remotePlayer.whereShouldRocketsAttack(any(), eq(territory("Poland", gameData))))
          .thenReturn(territory("Karelia S.S.R.", gameData));
      final BattleDelegate battleDelegate = battleDelegate(gameData);
      battleDelegate.setDelegateBridgeAndPlayer(bridge);
      battleDelegate.start();
    }

    private int factoryDamage(final String territory, final GameData gameData) {
      return territory(territory, gameData)
          .getMatches(u -> u.getType().equals(factory(gameData)))
          .get(0)
          .getUnitDamage();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rocketsOfEveryTerritoryFireOnce(final boolean sequentially) throws Exception {
      final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
      gameData.getProperties().set(TARGET_ROCKETS_SEQUENTIALLY_AND_AFTER_SBR, sequentially);
      final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
      advanceToStep(bridge, "germanBattle");
      giveRocketsTo(germans(gameData), bridge);
      // two guns in each territory: after they fire, only one of them is marked as moved
      addTo(territory("Germany", gameData), aaGun(gameData).create(1, germans(gameData)));
      addTo(territory("Poland", gameData), aaGun(gameData).create(2, germans(gameData)));

      fightBattles(gameData);
      final GameData loaded = loadSave();
      fightBattles(loaded);

      assertThat(factoryDamage("United Kingdom", gameData)).isEqualTo(1);
      assertThat(factoryDamage("Karelia S.S.R.", gameData)).isEqualTo(1);
      assertThat(factoryDamage("United Kingdom", loaded)).isEqualTo(1);
      assertThat(factoryDamage("Karelia S.S.R.", loaded)).isEqualTo(1);
    }

    private void endMoves(final GameData gameData, final int diceValue) {
      final IDelegateBridge bridge = newBridge(gameData, diceValue);
      final Player remotePlayer = bridge.getRemotePlayer();
      when(remotePlayer.whereShouldRocketsAttack(any(), any()))
          .thenReturn(territory("United Kingdom", gameData));
      final MoveDelegate moveDelegate = moveDelegate(gameData);
      moveDelegate.setDelegateBridgeAndPlayer(bridge);
      moveDelegate.start();
      moveDelegate.end();
    }

    /** In the first edition, one rocket fires at the end of the non combat move. */
    @Test
    void rocketOfTheFirstEditionDoesNotRollAgain() throws Exception {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      gameData.getProperties().set(WW2V2, false);
      gameData.getProperties().set(ALL_ROCKETS_ATTACK, false);
      final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
      advanceToStep(bridge, "germanNonCombatMove");
      giveRocketsTo(germans(gameData), bridge);
      final int pusBefore = british(gameData).getResources().getQuantity(PUS);

      endMoves(gameData, 1);
      final GameData loaded = loadSave();
      endMoves(loaded, 6);

      assertThat(british(gameData).getResources().getQuantity(PUS)).isEqualTo(pusBefore - 1);
      assertThat(british(loaded).getResources().getQuantity(PUS)).isEqualTo(pusBefore - 1);
    }
  }

  /** World War II v3: the rocket damages the factory instead. */
  @Nested
  class DamagingFactories extends AbstractClientSettingTestCase {
    private final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
    private final GamePlayer germans = germans(gameData);
    private final GamePlayer british = british(gameData);
    private final Territory unitedKingdom = territory("United Kingdom", gameData);
    private final Unit britishFactory =
        unitedKingdom.getMatches(u -> u.getType().equals(factory(gameData))).get(0);
    private final IDelegateBridge bridge = newDelegateBridge(germans);

    DamagingFactories() {
      advanceToStep(bridge, "germanBattle");
    }

    @Test
    void rollIsAddedToTheDamageOfTheFactory() {
      giveRocketsTo(germans, bridge);
      when(bridge.getRemotePlayer().whereShouldRocketsAttack(any(), any()))
          .thenAnswer(
              invocation ->
                  invocation.<Collection<Territory>>getArgument(0).contains(unitedKingdom)
                      ? unitedKingdom
                      : null);
      whenGetRandom(bridge).thenAnswer(withDiceValues(4));
      final int pusBefore = british.getResources().getQuantity(PUS);

      fireRockets(bridge);

      assertThat(britishFactory.getUnitDamage()).isEqualTo(4);
      assertThat(british.getResources().getQuantity(PUS)).isEqualTo(pusBefore);
    }
  }
}
