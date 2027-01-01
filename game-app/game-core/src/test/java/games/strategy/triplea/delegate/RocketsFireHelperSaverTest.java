package games.strategy.triplea.delegate;

import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.ObjectGraphDiff;
import games.strategy.engine.data.serializer.SaverSupport;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import org.junit.jupiter.api.Test;

class RocketsFireHelperSaverTest {
  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final Territory germany = territory("Germany", gameData);
  private final Territory westernEurope = territory("Western Europe", gameData);
  private final Territory unitedKingdom = territory("United Kingdom", gameData);
  private final Territory caucasus = territory("Caucasus", gameData);
  private final RocketsFireHelper rockets = new RocketsFireHelper();

  private JsonObject write() {
    final String json = SaverSupport.writeNested(rockets, new GameRefResolver(gameData)).toString();
    return JsonParser.parseString(json).getAsJsonObject();
  }

  private RocketsFireHelper read(final JsonObject json) {
    return (RocketsFireHelper) SaverSupport.readNested(json, new GameRefResolver(gameData));
  }

  /** One aims at a unit and the other at a territory, and only one is still to fire. */
  @Test
  void aimedRocketsAreReadAsTheyWere() {
    rockets.attackedTerritories.put(westernEurope, unitedKingdom);
    rockets.attackedUnits.put(westernEurope, unitedKingdom.getUnits().iterator().next());
    rockets.attackedTerritories.put(germany, caucasus);
    rockets.attackedUnits.put(germany, null);
    rockets.attackingFromTerritories.add(germany);

    assertThat(ObjectGraphDiff.between(rockets, read(write()))).isEmpty();
  }

  @Test
  void rocketsStillToBeAimedAreReadAsTheyWere() {
    rockets.needToFindRocketTargets = true;

    assertThat(ObjectGraphDiff.between(rockets, read(write()))).isEmpty();
  }

  /** The order decides which rocket gets which roll. */
  @Test
  void rocketsFireInTheSameOrder() {
    for (final Territory from : gameData.getMap().getTerritories()) {
      rockets.attackedTerritories.put(from, unitedKingdom);
      rockets.attackingFromTerritories.add(from);
    }

    assertThat(read(write()).attackingFromTerritories)
        .containsExactlyElementsOf(rockets.attackingFromTerritories);
  }

  @Test
  void rocketWithoutTargetIsRefused() {
    rockets.attackingFromTerritories.add(germany);
    final JsonObject json = write();

    assertThatThrownBy(() -> read(json))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageStartingWith("Rockets fire from a territory without a target");
  }

  @Test
  void missingFieldOfAttackIsRefused() {
    rockets.attackedTerritories.put(germany, caucasus);
    for (final String field : List.of("from", "target", "targetUnit")) {
      final JsonObject json = write();
      json.getAsJsonObject("state")
          .getAsJsonArray("attacks")
          .get(0)
          .getAsJsonObject()
          .remove(field);

      assertThatThrownBy(() -> read(json))
          .isInstanceOf(JsonParseException.class)
          .hasMessageStartingWith("No '" + field + "' in");
    }
  }
}
