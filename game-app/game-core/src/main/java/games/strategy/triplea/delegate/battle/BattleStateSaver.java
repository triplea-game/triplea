package games.strategy.triplea.delegate.battle;

import static com.google.common.base.Preconditions.checkNotNull;

import com.google.gson.JsonObject;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.JsonValues;
import games.strategy.engine.data.serializer.SaveFields;
import games.strategy.engine.data.serializer.SaverSupport;
import games.strategy.engine.data.serializer.TextSaver;
import games.strategy.triplea.delegate.RocketsFireHelper;
import java.util.UUID;

/**
 * Text serializer for {@code BattleExtendedDelegateState}. The {@code BattleTracker} holds the
 * battles; the current battle, if there is one, is the id of one of them.
 */
public final class BattleStateSaver implements TextSaver<BattleExtendedDelegateState> {
  private static final String BATTLES = "battles";

  /** Next to the state of the tracker, so that neither can be lost without the other. */
  private static final String CURRENT = "current";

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
    json.add(BATTLES, writeBattles(s, refs));
    return json;
  }

  private static JsonObject writeBattles(
      final BattleExtendedDelegateState s, final GameRefResolver refs) {
    final JsonObject json = SaverSupport.writeNested(s.battleTracker, refs);
    json.addProperty(
        CURRENT,
        s.currentBattle == null
            ? null
            : findPending(s.currentBattle.getBattleId(), s.battleTracker).getBattleId().toString());
    return json;
  }

  /** Without its battles, the game would go on as if there were none. */
  @Override
  public boolean hasDefault(final String field) {
    return !BATTLES.equals(field);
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
    readBattles(s, new SaveFields(json, refs).fields(BATTLES));
    return s;
  }

  private static void readBattles(final BattleExtendedDelegateState s, final SaveFields in) {
    s.battleTracker = (BattleTracker) checkNotNull(SaverSupport.readNested(in.json(), in.refs()));
    s.currentBattle = in.orNull(CURRENT, field -> findPending(in.id(field), s.battleTracker));
  }

  private static IBattle findPending(final UUID id, final BattleTracker tracker) {
    final IBattle battle = tracker.getPendingBattle(id);
    if (battle == null) {
      throw new IllegalStateException("The current battle is not a pending one: " + id);
    }
    return battle;
  }
}
