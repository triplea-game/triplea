package games.strategy.engine.framework;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.gameparser.GameParser;
import games.strategy.engine.data.properties.IEditableProperty;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.JsonValues;
import games.strategy.engine.data.serializer.PropertyValues;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.experimental.UtilityClass;

/**
 * The record of a text save that says how the game started: on which map, with which ids for the
 * units that the map places, and with which options.
 */
@UtilityClass
class GameStartRecord {

  static JsonObject write(final GameData data) {
    final JsonObject json = new JsonObject();
    json.addProperty(TextGameDataFormat.SECTION, TextGameDataFormat.SECTION_START);
    json.add("map", MapPointer.of(data).toJson());
    json.add("units", writeUnits(data));
    writeChoices(data, json);
    return json;
  }

  /** Writes what the players chose before the game started: its options, and who doesn't play. */
  static void writeChoices(final GameData data, final JsonObject json) {
    final GameRefResolver refs = new GameRefResolver(data);
    json.add("options", writeOptions(data.getProperties().getEditablePropertiesByName(), refs));
    json.add("playerOptions", writeOptions(data.getProperties().getPlayerPropertiesByName(), refs));
    final JsonArray disabledPlayers = new JsonArray();
    data.getPlayerList().getPlayers().stream()
        .filter(GamePlayer::getIsDisabled)
        .forEach(player -> disabledPlayers.add(player.getName()));
    json.add("disabledPlayers", disabledPlayers);
  }

  /** The ids in order, grouped by type, so that a reader notices that its map has other units. */
  private static JsonArray writeUnits(final GameData data) {
    final JsonArray groups = new JsonArray();
    String lastType = null;
    JsonArray ids = new JsonArray();
    for (final UUID id : data.getStartingUnitIds()) {
      final String type = data.getUnits().get(id).getType().getName();
      if (!type.equals(lastType)) {
        lastType = type;
        ids = new JsonArray();
        final JsonObject group = new JsonObject();
        group.addProperty("type", type);
        group.add("ids", ids);
        groups.add(group);
      }
      ids.add(id.toString());
    }
    return groups;
  }

  private static JsonObject writeOptions(
      final Map<String, IEditableProperty<?>> options, final GameRefResolver refs) {
    final JsonObject json = new JsonObject();
    options.forEach(
        (name, option) -> json.add(name, PropertyValues.write(option.getValue(), refs)));
    return json;
  }

  /** Returns the game as it was before the first change, read from the game's XML file. */
  static GameData read(final JsonObject json, final Path gameXml) throws IOException {
    final List<UUID> unitIds = new ArrayList<>();
    final List<String> unitTypes = new ArrayList<>();
    for (final JsonElement group : json.getAsJsonArray("units")) {
      final String type = JsonValues.toText(group.getAsJsonObject().get("type"));
      for (final JsonElement id : group.getAsJsonObject().getAsJsonArray("ids")) {
        unitIds.add(UUID.fromString(JsonValues.toText(id)));
        unitTypes.add(type);
      }
    }
    final GameData data =
        GameParser.parse(gameXml, unitIds)
            .orElseThrow(
                () ->
                    new IOException(
                        "Could not read the game "
                            + gameXml
                            + ". Be sure to use the latest TripleA."));
    checkUnitTypes(data, unitTypes);
    // like in a game that was loaded from any other save
    data.setAttachmentOrderAndValues(null);
    readChoices(json, data);
    return data;
  }

  /** Reads what {@link #writeChoices} wrote into a game that has not started yet. */
  static void readChoices(final JsonObject json, final GameData data) {
    readOptions(
        json.getAsJsonObject("options"), data, data.getProperties().getEditablePropertiesByName());
    readOptions(
        json.getAsJsonObject("playerOptions"),
        data,
        data.getProperties().getPlayerPropertiesByName());
    final Set<String> disabledPlayers = new HashSet<>();
    json.getAsJsonArray("disabledPlayers")
        .forEach(name -> disabledPlayers.add(JsonValues.toText(name)));
    data.preGameDisablePlayers(player -> disabledPlayers.contains(player.getName()));
  }

  private static void checkUnitTypes(final GameData data, final List<String> expectedTypes)
      throws IOException {
    final List<String> types =
        data.getStartingUnitIds().stream()
            .map(id -> data.getUnits().get(id).getType().getName())
            .toList();
    if (!types.equals(expectedTypes)) {
      throw new IOException("The map places other units than when the game was started");
    }
  }

  private static void readOptions(
      final JsonObject json, final GameData data, final Map<String, IEditableProperty<?>> options) {
    final GameRefResolver refs = new GameRefResolver(data);
    options.forEach(
        (name, option) -> {
          if (json.has(name)) {
            option.validateAndSet(PropertyValues.read(json.get(name), refs));
          }
        });
  }
}
