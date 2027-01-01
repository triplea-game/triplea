package games.strategy.triplea.delegate;

import com.google.gson.JsonObject;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.JsonValues;
import games.strategy.engine.data.serializer.SaverSupport;
import games.strategy.engine.data.serializer.TextSaver;

/**
 * Text serializer for {@code MoveExtendedDelegateState}: two flags and the PUs lost by territory.
 * The moves are in its {@code superState}, see {@link AbstractMoveStateSaver}.
 */
public final class MoveStateSaver implements TextSaver<MoveExtendedDelegateState> {

  @Override
  public Class<MoveExtendedDelegateState> type() {
    return MoveExtendedDelegateState.class;
  }

  @Override
  public JsonObject write(final MoveExtendedDelegateState s, final GameRefResolver refs) {
    final JsonObject json = new JsonObject();
    json.add("superState", SaverSupport.writeNested(s.superState, refs));
    json.addProperty("needToInitialize", s.needToInitialize);
    json.addProperty("needToDoRockets", s.needToDoRockets);
    json.add("pusLost", SaverSupport.writeEntityIntegerMap(s.pusLost, refs));
    return json;
  }

  @Override
  public MoveExtendedDelegateState read(final JsonObject json, final GameRefResolver refs) {
    final MoveExtendedDelegateState s = new MoveExtendedDelegateState();
    s.superState = SaverSupport.readNested(json.getAsJsonObject("superState"), refs);
    s.needToInitialize = JsonValues.toFlag(json.get("needToInitialize"));
    s.needToDoRockets = JsonValues.toFlag(json.get("needToDoRockets"));
    s.pusLost =
        SaverSupport.readEntityIntegerMap(json.getAsJsonArray("pusLost"), refs, Territory.class);
    return s;
  }
}
