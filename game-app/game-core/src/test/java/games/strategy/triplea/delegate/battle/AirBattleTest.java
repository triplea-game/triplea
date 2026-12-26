package games.strategy.triplea.delegate.battle;

import static games.strategy.triplea.Constants.AIR_BATTLE_ATTACKERS_CAN_RETREAT;
import static games.strategy.triplea.Constants.AIR_BATTLE_DEFENDERS_CAN_RETREAT;
import static games.strategy.triplea.Constants.AIR_BATTLE_ROUNDS;
import static games.strategy.triplea.Constants.DAMAGE_FROM_BOMBING_DONE_TO_UNITS_INSTEAD_OF_TERRITORIES;
import static games.strategy.triplea.Constants.RAIDS_MAY_BE_PRECEEDED_BY_AIR_BATTLES;
import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.bomber;
import static games.strategy.triplea.delegate.GameDataTestUtil.factory;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.italians;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static games.strategy.triplea.delegate.MockDelegateBridge.whenGetRandom;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.player.Player;
import games.strategy.triplea.delegate.AbstractMoveDelegate;
import games.strategy.triplea.delegate.DescribableStep;
import games.strategy.triplea.delegate.IExecutable;
import games.strategy.triplea.delegate.StepDescription;
import games.strategy.triplea.delegate.battle.AirBattle.StepKind;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.triplea.io.IoUtils;

/** Russian planes attack the Italians. In the air, fighters attack at 1 and defend at 2. */
class AirBattleTest extends AbstractClientSettingTestCase {
  private static final int HIT = 1;
  private static final int MISS = 6;

  private final GameData gameData = TestMapGameData.AIR_BATTLE.getGameData();
  private final GamePlayer russians = russians(gameData);
  private final GamePlayer italians = italians(gameData);
  private final IDelegateBridge bridge = newDelegateBridge(russians);
  private final BattleTracker tracker = AbstractMoveDelegate.getBattleTracker(gameData);

  @BeforeEach
  void startRussianBattle() {
    advanceToStep(bridge, "russianBattle");
  }

  /** Every attacking plane rolls the first number and every defending plane the second. */
  private void givenRolls(final int attackerRoll, final int defenderRoll) {
    whenGetRandom(bridge)
        .thenAnswer(
            invocation -> {
              final int[] rolls = new int[invocation.<Integer>getArgument(1)];
              final String annotation = invocation.getArgument(4);
              Arrays.fill(
                  rolls, (annotation.contains("Attackers Fire") ? attackerRoll : defenderRoll) - 1);
              return rolls;
            });
  }

  @ParameterizedTest
  @EnumSource
  void stepCreatedFromADescriptionIsOfTheDescribedKind(final StepKind kind) {
    final AirBattle battle =
        new AirBattle(
            territory("blue middle 2", gameData),
            BattleType.AIR_BATTLE,
            gameData,
            russians,
            tracker);

    final IExecutable step =
        battle.createStep(
            new StepDescription(
                kind, List.of(battle.new AttackersFire(), battle.new DefendersFire())));

    assertThat(((DescribableStep) step).describe().name()).isEqualTo(kind.name());
  }

  @Nested
  class BeforeANormalBattle {
    private final Territory battleSite = territory("blue middle 2", gameData);
    private final Unit italianFighter = fighter(gameData).create(1, italians).get(0);

    private IBattle attackWith(final List<Unit> attackers) {
      addTo(battleSite, List.of(italianFighter));
      addTo(battleSite, attackers);
      tracker.addBattle(
          new Route(territory("red middle 2", gameData), battleSite),
          attackers,
          russians,
          bridge,
          null,
          null);
      return tracker.getPendingBattle(battleSite, BattleType.AIR_BATTLE);
    }

    private IBattle normalBattle() {
      return tracker.getPendingBattle(battleSite, BattleType.NORMAL);
    }

    @Test
    void defenderShotDownIsGoneBeforeTheNormalBattle() {
      final List<Unit> fighters = fighter(gameData).create(2, russians);
      final IBattle airBattle = attackWith(fighters);
      assertThat(tracker.getBlocked(airBattle)).containsExactly(normalBattle());
      givenRolls(HIT, MISS);

      airBattle.fight(bridge);

      assertThat(airBattle.getWhoWon()).isEqualTo(IBattle.WhoWon.ATTACKER);
      assertThat(battleSite.getUnits()).doesNotContain(italianFighter).containsAll(fighters);
      assertThat(normalBattle().getAttackingUnits()).containsExactlyInAnyOrderElementsOf(fighters);
      assertThat(tracker.getPendingBattle(battleSite, BattleType.AIR_BATTLE)).isNull();
    }

    @Test
    void normalBattleIsLostWhenAllAttackersAreShotDown() {
      final List<Unit> fighters = fighter(gameData).create(1, russians);
      final IBattle airBattle = attackWith(fighters);
      final IBattle normalBattle = normalBattle();
      givenRolls(MISS, HIT);

      airBattle.fight(bridge);

      assertThat(airBattle.getWhoWon()).isEqualTo(IBattle.WhoWon.DEFENDER);
      assertThat(battleSite.getUnits())
          .contains(italianFighter)
          .doesNotContainAnyElementsOf(fighters);
      assertThat(normalBattle.getWhoWon()).isEqualTo(IBattle.WhoWon.DEFENDER);
      assertThat(tracker.getPendingBattles(battleSite)).isEmpty();
    }

    @Test
    void groundUnitsStillAttackWhenTheirEscortIsShotDown() {
      final List<Unit> escort = fighter(gameData).create(1, russians);
      final List<Unit> infantry = infantry(gameData).create(2, russians);
      final IBattle airBattle =
          attackWith(Stream.concat(escort.stream(), infantry.stream()).toList());
      givenRolls(MISS, HIT);

      airBattle.fight(bridge);

      assertThat(normalBattle().getAttackingUnits()).containsExactlyInAnyOrderElementsOf(infantry);
    }

    @Test
    void suicideAttackersAreGoneBeforeTheNormalBattle() throws Exception {
      fighter(gameData).getUnitAttachment().getPropertyOrThrow("isSuicideOnAttack").setValue(true);
      final List<Unit> fighters = fighter(gameData).create(1, russians);
      final IBattle airBattle = attackWith(fighters);
      givenRolls(HIT, MISS);

      airBattle.fight(bridge);

      assertThat(battleSite.getUnits()).doesNotContainAnyElementsOf(fighters);
      assertThat(tracker.getPendingBattles(battleSite)).isEmpty();
    }

    @Test
    void planesFireAtTheSameTimeSoBothSidesCanBeShotDown() {
      final List<Unit> fighters = fighter(gameData).create(1, russians);
      final IBattle airBattle = attackWith(fighters);
      givenRolls(HIT, HIT);

      airBattle.fight(bridge);

      assertThat(battleSite.getUnits())
          .doesNotContain(italianFighter)
          .doesNotContainAnyElementsOf(fighters);
    }

    @Test
    void airBattleEndsAfterOneRoundEvenIfNobodyIsHit() {
      final List<Unit> fighters = fighter(gameData).create(2, russians);
      final IBattle airBattle = attackWith(fighters);
      givenRolls(MISS, MISS);

      airBattle.fight(bridge);

      assertThat(airBattle.getWhoWon()).isEqualTo(IBattle.WhoWon.DRAW);
      assertThat(battleSite.getUnits()).contains(italianFighter).containsAll(fighters);
      assertThat(normalBattle().getAttackingUnits()).containsExactlyInAnyOrderElementsOf(fighters);
    }

    @Test
    void everyRoundButTheLastAsksTheAttackerAndThenTheDefenderToRetreat() {
      gameData.getProperties().set(AIR_BATTLE_ROUNDS, 3);
      gameData.getProperties().set(AIR_BATTLE_ATTACKERS_CAN_RETREAT, true);
      gameData.getProperties().set(AIR_BATTLE_DEFENDERS_CAN_RETREAT, true);
      final IBattle airBattle = attackWith(fighter(gameData).create(2, russians));
      final Player player = bridge.getRemotePlayer();
      when(player.selectUnitsQuery(any(), any(), anyString())).thenReturn(List.of(italianFighter));
      givenRolls(MISS, MISS);

      airBattle.fight(bridge);

      final ArgumentCaptor<String> questions = ArgumentCaptor.forClass(String.class);
      verify(player, times(4)).retreatQuery(any(), anyBoolean(), any(), any(), questions.capture());
      assertThat(questions.getAllValues())
          .containsExactly(
              "Russians retreat?", "Italians retreat?", "Russians retreat?", "Italians retreat?");
    }

    @Test
    void defenderMayKeepItsPlanesOnTheGround() {
      gameData.getProperties().set(AIR_BATTLE_DEFENDERS_CAN_RETREAT, true);
      final IBattle airBattle = attackWith(fighter(gameData).create(2, russians));
      when(bridge.getRemotePlayer(italians).selectUnitsQuery(any(), any(), anyString()))
          .thenReturn(List.of());

      airBattle.fight(bridge);

      verify(bridge, never()).getRandom(anyInt(), anyInt(), any(), any(), anyString());
      assertThat(battleSite.getUnits()).contains(italianFighter);
      assertThat(italianFighter.getWasInAirBattle()).isTrue();
    }
  }

  @Nested
  class BeforeABombingRaid {
    private final Territory battleSite = territory("blue capitol", gameData);
    private final Unit russianBomber = bomber(gameData).create(1, russians).get(0);
    private Unit interceptor;

    @BeforeEach
    void allowInterceptors() throws Exception {
      gameData.getProperties().set(RAIDS_MAY_BE_PRECEEDED_BY_AIR_BATTLES, true);
      fighter(gameData).getUnitAttachment().getPropertyOrThrow("canIntercept").setValue(true);
      interceptor = battleSite.getMatches(u -> u.getType().equals(fighter(gameData))).get(0);
    }

    private IBattle raid() {
      addTo(battleSite, List.of(russianBomber));
      tracker.addBattle(
          new Route(territory("red capitol", gameData), battleSite),
          List.of(russianBomber),
          true,
          russians,
          bridge,
          null,
          null,
          null,
          false);
      return tracker.getPendingBattle(battleSite, BattleType.AIR_RAID);
    }

    private void givenInterceptors(final List<Unit> interceptors) {
      when(bridge.getRemotePlayer(italians).selectUnitsQuery(any(), any(), anyString()))
          .thenReturn(interceptors);
    }

    @Test
    void bomberThatSurvivesTheInterceptorsGoesOnToBomb() {
      final IBattle airRaid = raid();
      assertThat(tracker.getPendingBattle(battleSite, BattleType.BOMBING_RAID)).isNull();
      givenInterceptors(List.of(interceptor));
      givenRolls(MISS, MISS);

      airRaid.fight(bridge);

      assertThat(tracker.getPendingBattle(battleSite, BattleType.BOMBING_RAID).getAttackingUnits())
          .containsExactly(russianBomber);
    }

    @Test
    void bomberBombsOnceWhenGameSavedDuringTheNextBombersTargetQuestionIsLoaded() throws Exception {
      gameData.getProperties().set(DAMAGE_FROM_BOMBING_DONE_TO_UNITS_INSTEAD_OF_TERRITORIES, true);
      final Unit target = factory(gameData).create(1, italians).get(0);
      addTo(battleSite, List.of(target));
      final Unit secondBomber = bomber(gameData).create(1, russians).get(0);
      final IBattle airRaid = raid();
      addTo(battleSite, List.of(secondBomber));
      airRaid.addAttackChange(
          new Route(territory("red capitol", gameData), battleSite), List.of(secondBomber), null);
      givenInterceptors(List.of());
      final AtomicReference<byte[]> save = new AtomicReference<>();
      when(bridge.getRemotePlayer().whatShouldBomberBomb(any(), any(), any()))
          .thenReturn(target)
          .thenAnswer(
              invocation -> {
                save.set(IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, gameData)));
                return target;
              });

      airRaid.fight(bridge);
      final GameData loaded =
          IoUtils.readFromMemory(save.get(), GameDataManager::loadGame).orElseThrow();
      final Territory loadedSite = territory("blue capitol", loaded);
      final BattleTracker loadedTracker = AbstractMoveDelegate.getBattleTracker(loaded);
      final IDelegateBridge loadedBridge = newDelegateBridge(russians(loaded));
      when(loadedBridge.getRemotePlayer().whatShouldBomberBomb(any(), any(), any()))
          .thenReturn(loaded.getUnits().get(target.getId()));
      loadedTracker.getPendingBattle(loadedSite, BattleType.AIR_RAID).fight(loadedBridge);

      assertThat(
              loadedTracker
                  .getPendingBattle(loadedSite, BattleType.BOMBING_RAID)
                  .getAttackingUnits())
          .containsExactlyInAnyOrder(
              loaded.getUnits().get(russianBomber.getId()),
              loaded.getUnits().get(secondBomber.getId()));
    }

    @Test
    void bomberShotDownByInterceptorsDoesNotBomb() {
      final IBattle airRaid = raid();
      givenInterceptors(List.of(interceptor));
      givenRolls(MISS, HIT);

      airRaid.fight(bridge);

      assertThat(battleSite.getUnits()).doesNotContain(russianBomber);
      assertThat(tracker.getPendingBattle(battleSite, BattleType.BOMBING_RAID)).isNull();
    }

    @Test
    void bomberGoesOnToBombWhenTheDefenderLaunchesNoInterceptors() {
      final IBattle airRaid = raid();
      givenInterceptors(List.of());

      airRaid.fight(bridge);

      verify(bridge, never()).getRandom(anyInt(), anyInt(), any(), any(), anyString());
      assertThat(tracker.getPendingBattle(battleSite, BattleType.BOMBING_RAID).getAttackingUnits())
          .containsExactly(russianBomber);
    }
  }
}
