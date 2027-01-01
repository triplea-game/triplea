package games.strategy.triplea.delegate.battle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.serializer.GameDataOracle;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.triplea.delegate.ExecutionStack;
import games.strategy.triplea.delegate.IExecutable;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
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

  @Nested
  class WithCurrentBattle {
    private final BattleExtendedDelegateState state = sampleState();
    private final MustFightBattle battle =
        new MustFightBattle(
            gameData.getMap().getTerritoryOrThrow("Germany"),
            gameData.getPlayerList().getPlayerId("Russians"),
            gameData,
            state.battleTracker);

    WithCurrentBattle() {
      state.battleTracker.pendingBattles.add(battle);
      state.currentBattle = battle;
    }

    private JsonObject write() {
      return new BattleStateSaver().write(state, new GameRefResolver(gameData));
    }

    private BattleExtendedDelegateState read(final JsonObject json) {
      return new BattleStateSaver().read(json, new GameRefResolver(gameData));
    }

    @Test
    void currentBattleIsOneOfTheBattlesInTheTracker() {
      final BattleExtendedDelegateState read = read(write());

      assertThat(read.currentBattle)
          .isNotNull()
          .isSameAs(read.battleTracker.getPendingBattle(battle.getBattleId()));
    }

    @Test
    void currentBattleThatIsNotPendingIsRefused() {
      final JsonObject json = write();
      json.getAsJsonObject("battles").addProperty("current", new UUID(0, 1).toString());

      assertThatThrownBy(() -> read(json))
          .isInstanceOf(IllegalStateException.class)
          .hasMessageStartingWith("The current battle is not a pending one");
    }

    @Test
    void missingCurrentBattleIsRefused() {
      final JsonObject json = write();
      json.getAsJsonObject("battles").remove("current");

      assertThatThrownBy(() -> read(json))
          .isInstanceOf(JsonParseException.class)
          .hasMessageStartingWith("No 'current' in");
    }

    @Test
    void currentBattleThatIsNotPendingIsNotWritten() {
      state.battleTracker.pendingBattles.clear();

      assertThatThrownBy(this::write)
          .isInstanceOf(IllegalStateException.class)
          .hasMessageStartingWith("The current battle is not a pending one");
    }

    @Test
    void battleWithStepWithoutDescriptionIsNotWritten() {
      battle.getStack().push(new StepOfOldSave());

      assertThatThrownBy(this::write)
          .isInstanceOf(IllegalStateException.class)
          .hasMessageStartingWith("Step without a description");
    }
  }

  private static class StepOfOldSave implements IExecutable {
    private static final long serialVersionUID = 1L;

    @Override
    public void execute(final ExecutionStack stack, final IDelegateBridge bridge) {}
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
    state.battleTracker.pendingBattles.add(battle);
    state.currentBattle = battle;
    final GameRefResolver refs = new GameRefResolver(gameData);

    final BattleStateSaver saver = new BattleStateSaver();
    final BattleExtendedDelegateState reloaded = saver.read(saver.write(state, refs), refs);

    assertThat(reloaded.currentBattle.getBattleId()).isEqualTo(battle.getBattleId());
    assertThat(((MustFightBattle) reloaded.currentBattle).battleTracker)
        .isSameAs(reloaded.battleTracker);
  }
}
