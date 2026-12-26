package games.strategy.engine.data.serializer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.triplea.java.collections.IntegerMap;

class SaverSupportTest {

  @Test
  void blobReloadsTheGamesOwnEntitiesAndNotCopies() {
    final GameData data = TestMapGameData.REVISED.getGameData();
    final Territory germany = data.getMap().getTerritoryOrThrow("Germany");
    final Unit unit = germany.getUnits().iterator().next();
    final GameRefResolver refs = new GameRefResolver(data);

    final JsonObject json =
        SaverSupport.writeNested(new ArrayList<>(List.of(data, germany, unit)), refs);
    final List<?> reloaded = (List<?>) SaverSupport.readNested(json, refs);

    assertThat(reloaded.get(0)).isSameAs(data);
    assertThat(reloaded.get(1)).isSameAs(germany);
    assertThat(reloaded.get(2)).isSameAs(unit);
  }

  @Test
  void blobWithUnitMissingFromTheGameFailsToLoad() {
    final GameData data = TestMapGameData.REVISED.getGameData();
    final Unit unit = data.getUnits().iterator().next();
    final JsonObject json =
        SaverSupport.writeNested(new ArrayList<>(List.of(unit)), new GameRefResolver(data));

    // unit ids are random, so another copy of the map has none of these units
    final GameRefResolver otherGame = new GameRefResolver(TestMapGameData.REVISED.getGameData());

    assertThatThrownBy(() -> SaverSupport.readNested(json, otherGame))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining(unit.getId().toString());
  }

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
