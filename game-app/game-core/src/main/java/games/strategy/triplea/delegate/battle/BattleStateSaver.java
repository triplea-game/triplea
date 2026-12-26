package games.strategy.triplea.delegate.battle;

import com.google.gson.JsonObject;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.JsonValues;
import games.strategy.engine.data.serializer.SaverSupport;
import games.strategy.engine.data.serializer.TextSaver;
import games.strategy.triplea.delegate.RocketsFireHelper;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Text serializer for {@code BattleExtendedDelegateState}. The ten phase flags are written
 * natively; the {@code BattleTracker}, the {@code IBattle currentBattle} (non-null only during
 * active resolution) and the optional {@code RocketsFireHelper} ride through {@link
 * SaverSupport#writeNested} as Java blobs, because battles are not yet text-encoded.
 */
public final class BattleStateSaver implements TextSaver<BattleExtendedDelegateState> {

  @Override
  public Class<BattleExtendedDelegateState> type() {
    return BattleExtendedDelegateState.class;
  }

  @Override
  public JsonObject write(final BattleExtendedDelegateState s, final GameRefResolver refs) {
    final JsonObject json = new JsonObject();
    json.add("superState", SaverSupport.writeNested(s.superState, refs));
    json.addProperty("needToInitialize", s.needToInitialize);
    json.addProperty("needToScramble", s.needToScramble);
    json.addProperty("needToCreateRockets", s.needToCreateRockets);
    json.addProperty("needToKamikazeSuicideAttacks", s.needToKamikazeSuicideAttacks);
    json.addProperty("needToClearEmptyAirBattleAttacks", s.needToClearEmptyAirBattleAttacks);
    json.addProperty("needToAddBombardmentSources", s.needToAddBombardmentSources);
    json.addProperty("needToFireRockets", s.needToFireRockets);
    json.addProperty("needToRecordBattleStatistics", s.needToRecordBattleStatistics);
    json.addProperty("needToCheckDefendingPlanesCanLand", s.needToCheckDefendingPlanesCanLand);
    json.addProperty("needToCleanup", s.needToCleanup);
    json.add("rocketHelper", SaverSupport.writeNested(s.rocketHelper, refs));
    // One blob for both: the current battle is one of the tracker's pending battles and points back
    // at the tracker. In separate blobs it reloads as a different battle, and BattleDelegate then
    // refuses to go on with it.
    json.add(
        "battles",
        SaverSupport.writeNested(
            new ArrayList<>(Arrays.asList(s.battleTracker, s.currentBattle)), refs));
    return json;
  }

  @Override
  public BattleExtendedDelegateState read(final JsonObject json, final GameRefResolver refs) {
    final BattleExtendedDelegateState s = new BattleExtendedDelegateState();
    s.superState = SaverSupport.readNested(json.getAsJsonObject("superState"), refs);
    s.needToInitialize = JsonValues.toFlag(json.get("needToInitialize"));
    s.needToScramble = JsonValues.toFlag(json.get("needToScramble"));
    s.needToCreateRockets = JsonValues.toFlag(json.get("needToCreateRockets"));
    s.needToKamikazeSuicideAttacks = JsonValues.toFlag(json.get("needToKamikazeSuicideAttacks"));
    s.needToClearEmptyAirBattleAttacks =
        JsonValues.toFlag(json.get("needToClearEmptyAirBattleAttacks"));
    s.needToAddBombardmentSources = JsonValues.toFlag(json.get("needToAddBombardmentSources"));
    s.needToFireRockets = JsonValues.toFlag(json.get("needToFireRockets"));
    s.needToRecordBattleStatistics = JsonValues.toFlag(json.get("needToRecordBattleStatistics"));
    s.needToCheckDefendingPlanesCanLand =
        JsonValues.toFlag(json.get("needToCheckDefendingPlanesCanLand"));
    s.needToCleanup = JsonValues.toFlag(json.get("needToCleanup"));
    s.rocketHelper =
        (RocketsFireHelper) SaverSupport.readNested(json.getAsJsonObject("rocketHelper"), refs);
    final List<?> battles =
        (List<?>) SaverSupport.readNested(json.getAsJsonObject("battles"), refs);
    s.battleTracker = (BattleTracker) battles.get(0);
    s.currentBattle = (IBattle) battles.get(1);
    return s;
  }
}
