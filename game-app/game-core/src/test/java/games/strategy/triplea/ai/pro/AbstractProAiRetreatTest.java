package games.strategy.triplea.ai.pro;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.bomber;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.japanese;
import static games.strategy.triplea.delegate.GameDataTestUtil.moveDelegate;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.player.PlayerBridge;
import games.strategy.triplea.Constants;
import games.strategy.triplea.delegate.ExecutionStack;
import games.strategy.triplea.delegate.battle.BattleState;
import games.strategy.triplea.delegate.battle.BattleTracker;
import games.strategy.triplea.delegate.battle.IBattle;
import games.strategy.triplea.delegate.battle.MustFightBattle;
import games.strategy.triplea.delegate.battle.steps.change.LandParatroopers;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.sonatype.goodies.prefs.memory.MemoryPreferences;

class AbstractProAiRetreatTest {
  private final GameData gameData = TestMapGameData.WW2V3_1942.getGameData();
  private final GamePlayer japanese = japanese(gameData);
  private final Territory buryatia = territory("Buryatia S.S.R.", gameData);
  private final List<Unit> landedInfantry = infantry(gameData).create(1, japanese);
  private final List<Unit> overlandInfantry = infantry(gameData).create(1, japanese);
  private final List<Unit> fighters = fighter(gameData).create(1, japanese);

  /**
   * Japan lands 1 infantry with 1 fighter overhead on the 3 Russian infantry in Buryatia, joined by
   * the given troops coming over land.
   */
  private MustFightBattle landInBuryatia(final List<Unit> overlandTroops) {
    landedInfantry.forEach(unit -> unit.setWasAmphibious(true));
    final List<Unit> attackers = new ArrayList<>(landedInfantry);
    attackers.addAll(overlandTroops);
    attackers.addAll(fighters);
    addTo(buryatia, attackers);
    final BattleTracker battleTracker = gameData.getBattleDelegate().getBattleTracker();
    battleTracker.addBattle(
        gameData
            .getMap()
            .getRouteOrElseThrow(territory("62 Sea Zone", gameData), buryatia, t -> true),
        attackers,
        japanese,
        newDelegateBridge(japanese),
        null,
        List.of());
    final IBattle battle = battleTracker.getPendingNonBombingBattle(buryatia);
    assertThat(battle.isAmphibious()).isTrue();
    return (MustFightBattle) battle;
  }

  /** A bomber flies 1 infantry from Manchuria into the battle in Buryatia and drops it there. */
  private void dropParatrooperInto(final MustFightBattle battle) {
    japanese.getTechAttachment().setParatroopers("true");
    final Territory manchuria = territory("Manchuria", gameData);
    final Unit bomber = bomber(gameData).create(japanese);
    final Unit paratrooper = infantry(gameData).create(japanese);
    addTo(manchuria, List.of(bomber, paratrooper));
    final IDelegateBridge bridge = newDelegateBridge(japanese);
    advanceToStep(bridge, "japaneseCombatMove");
    moveDelegate(gameData).setDelegateBridgeAndPlayer(bridge);
    moveDelegate(gameData).start();
    final var airdrop =
        new MoveDescription(
            List.of(bomber, paratrooper),
            new Route(manchuria, buryatia),
            Map.of(),
            Map.of(bomber, List.of(paratrooper)));
    assertThat(moveDelegate(gameData).performMove(airdrop)).isEmpty();
    new LandParatroopers(battle, battle).execute(new ExecutionStack(), bridge);
  }

  private Optional<Territory> askToRetreat(final IBattle battle, final boolean beta) {
    final PlayerBridge playerBridge = mock(PlayerBridge.class);
    when(playerBridge.getGameData()).thenReturn(gameData);
    ClientSetting.setPreferences(new MemoryPreferences());
    final ProAi ai = new ProAi("Test Name", "Test Player Label", beta);
    ai.initialize(playerBridge, japanese);
    try {
      return ai.retreatQuery(
          battle.getBattleId(), false, buryatia, List.of(buryatia), "Japanese retreat planes?");
    } finally {
      ai.stopGame();
    }
  }

  @Test
  void hardBetaRetreatsThePlaneLeftAloneInALostAmphibiousBattle() {
    final MustFightBattle battle = landInBuryatia(List.of());
    battle.markCasualties(landedInfantry, BattleState.Side.OFFENSE);

    assertThat(askToRetreat(battle, true)).contains(buryatia);
  }

  @Test
  void hardBetaFightsOnWhileAUnitThatLandedFromTheSeaIsAlive() {
    final MustFightBattle battle = landInBuryatia(List.of());

    assertThat(askToRetreat(battle, true)).isEmpty();
  }

  @Test
  void stockHardFightsOnWithThePlaneLeftAloneInALostAmphibiousBattle() {
    final MustFightBattle battle = landInBuryatia(List.of());
    battle.markCasualties(landedInfantry, BattleState.Side.OFFENSE);

    assertThat(askToRetreat(battle, false)).isEmpty();
  }

  @Test
  void hardBetaRetreatsOverlandTroopsWithThePlaneOnceTheLandedUnitsAreDead() {
    final MustFightBattle battle = landInBuryatia(overlandInfantry);
    battle.markCasualties(landedInfantry, BattleState.Side.OFFENSE);

    assertThat(askToRetreat(battle, true)).contains(buryatia);
  }

  @Test
  void hardBetaFightsOnWhenTheRulesKeepOverlandTroopsInTheLanding() {
    gameData.getProperties().set(Constants.PARTIAL_AMPHIBIOUS_RETREAT, false);
    final MustFightBattle battle = landInBuryatia(overlandInfantry);
    battle.markCasualties(landedInfantry, BattleState.Side.OFFENSE);

    assertThat(askToRetreat(battle, true)).isEmpty();
  }

  @Test
  void hardBetaFightsOnWhenTheBomberWouldLeaveItsParatrooperBehind() {
    final MustFightBattle battle = landInBuryatia(List.of());
    dropParatrooperInto(battle);
    battle.markCasualties(landedInfantry, BattleState.Side.OFFENSE);
    battle.markCasualties(fighters, BattleState.Side.OFFENSE);

    assertThat(askToRetreat(battle, true)).isEmpty();
  }
}
