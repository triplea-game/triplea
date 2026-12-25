package games.strategy.triplea.delegate;

import static games.strategy.triplea.Constants.PUS;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.factory;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.player.Player;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Collection;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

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
