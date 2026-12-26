package games.strategy.engine.data.serializer;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Resource;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.triplea.java.collections.IntegerMap;

class SaverSupportTest {

  @Test
  void typeWithoutSaverIsRefused() {
    final GameRefResolver refs = new GameRefResolver(TestMapGameData.REVISED.getGameData());
    final JsonObject json = new JsonObject();
    json.addProperty("encoding", "text");
    // a class that exists, but the label of its saver is the short name
    json.addProperty("type", "games.strategy.triplea.delegate.BaseDelegateState");
    json.add("state", new JsonObject());

    assertThatThrownBy(() -> SaverSupport.readNested(json, refs))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage(
            "Save contains an unknown type: games.strategy.triplea.delegate.BaseDelegateState");
  }

  @Test
  void stateWithoutSaverIsNotWritten() {
    final GameRefResolver refs = new GameRefResolver(TestMapGameData.REVISED.getGameData());

    assertThatThrownBy(() -> SaverSupport.writeNested("no state is a text", refs))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("No saver for class java.lang.String");
  }

  @Test
  void numberOfAnEntityThatIsNoIntIsRefused() {
    final GameData data = TestMapGameData.REVISED.getGameData();
    final GameRefResolver refs = new GameRefResolver(data);
    final Resource pus = data.getResourceList().getResourceOrThrow("PUs");
    final JsonArray json =
        SaverSupport.writeEntityIntegerMap(new IntegerMap<>(Map.of(pus, 7)), refs);
    // Gson reads this as 7
    json.get(0).getAsJsonObject().addProperty("value", 4294967303L);

    assertThatThrownBy(() -> SaverSupport.readEntityIntegerMap(json, refs, Resource.class))
        .isInstanceOf(ArithmeticException.class);
  }
}
