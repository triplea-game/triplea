package games.strategy.triplea.delegate.battle;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.serializer.GameDataOracle;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.triplea.xml.TestMapGameData;
import org.junit.jupiter.api.Test;

class BattleStateSaverTest {

  private final GameData gameData = TestMapGameData.REVISED.getGameData();

  private BattleExtendedDelegateState sampleState() {
    final BattleExtendedDelegateState s = new BattleExtendedDelegateState();
    // superState is a package-private delegate-package type not visible here; null exercises the
    // "none" nested path and is a valid Serializable state for the round-trip.
    s.superState = null;
    s.needToInitialize = true;
    s.needToScramble = true;
    s.needToCreateRockets = true;
    s.needToKamikazeSuicideAttacks = true;
    s.needToClearEmptyAirBattleAttacks = true;
    s.needToAddBombardmentSources = true;
    s.needToFireRockets = true;
    s.needToRecordBattleStatistics = true;
    s.needToCheckDefendingPlanesCanLand = true;
    s.needToCleanup = true;
    s.battleTracker = new BattleTracker();
    s.rocketHelper = null;
    s.currentBattle = null;
    return s;
  }

  @Test
  void saverRoundTripsState() {
    GameDataOracle.assertStateRoundTrips(new BattleStateSaver(), sampleState(), gameData);
  }

  @Test
  void currentBattleStillBelongsToTheBattleTracker() {
    final BattleExtendedDelegateState state = sampleState();
    final MustFightBattle battle =
        new MustFightBattle(
            gameData.getMap().getTerritoryOrThrow("Germany"),
            gameData.getPlayerList().getPlayerId("Russians"),
            gameData,
            state.battleTracker);
    state.currentBattle = battle;
    final GameRefResolver refs = new GameRefResolver(gameData);

    final BattleStateSaver saver = new BattleStateSaver();
    final BattleExtendedDelegateState reloaded = saver.read(saver.write(state, refs), refs);

    assertThat(reloaded.currentBattle.getBattleId()).isEqualTo(battle.getBattleId());
    assertThat(((MustFightBattle) reloaded.currentBattle).battleTracker)
        .isSameAs(reloaded.battleTracker);
  }
}
