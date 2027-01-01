package games.strategy.engine.framework;

import com.google.gson.JsonObject;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.serializer.JsonValues;
import java.util.ArrayList;
import java.util.List;
import lombok.experimental.UtilityClass;

/**
 * The record of a text save that has a hash for each field of the game's objects. Loading builds
 * the game again, so another release of the engine can make another game of the same save, eg:
 * because the default of an attachment's property changed. The hashes tell that, and in which
 * field.
 */
@UtilityClass
class GameHashRecord {

  static JsonObject write(final GameData data) {
    final JsonObject hashes = new JsonObject();
    SavedGameDiff.hashFields(data).forEach(hashes::addProperty);
    final JsonObject json = new JsonObject();
    json.addProperty(TextGameDataFormat.SECTION, TextGameDataFormat.SECTION_HASHES);
    json.add("fields", hashes);
    return json;
  }

  /**
   * Returns the names of the fields in which {@code data} differs from the saved game. A field that
   * only one of the two releases has makes no difference.
   */
  static List<String> findDifferences(final JsonObject json, final GameData data) {
    final JsonObject savedHashes = json.getAsJsonObject("fields");
    final List<String> differences = new ArrayList<>();
    SavedGameDiff.hashFields(data)
        .forEach(
            (field, hash) -> {
              if (savedHashes.has(field)
                  && !hash.equals(JsonValues.toText(savedHashes.get(field)))) {
                differences.add(field);
              }
            });
    return differences;
  }
}
