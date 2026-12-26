package games.strategy.engine.framework;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GameSequence;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.properties.GameProperties;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.JsonValues;
import games.strategy.engine.data.serializer.PropertyValues;
import games.strategy.triplea.attachments.AbstractRulesAttachment;
import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import lombok.experimental.UtilityClass;

/**
 * The record of a text save that holds the values that a game changes without a {@code Change}, so
 * that the history doesn't bring them back.
 */
@UtilityClass
class GameProgressRecord {

  static JsonObject write(final GameRefResolver refs) {
    final GameData data = refs.getData();
    final GameSequence sequence = data.getSequence();
    final JsonObject json = new JsonObject();
    json.addProperty(TextGameDataFormat.SECTION, TextGameDataFormat.SECTION_PROGRESS);
    json.addProperty("round", sequence.getRound());
    json.addProperty("stepIndex", sequence.getStepIndex());
    json.addProperty("stepName", sequence.getStep().getName());
    final JsonArray runCounts = new JsonArray();
    final JsonArray maxRunCounts = new JsonArray();
    for (final GameStep step : sequence) {
      runCounts.add(step.getRunCount());
      maxRunCounts.add(step.getMaxRunCount());
    }
    json.add("runCounts", runCounts);
    json.add("maxRunCounts", maxRunCounts);
    json.add("properties", writeProperties(data.getProperties(), refs));
    json.add("eachMultiples", writeEachMultiples(data, refs));
    return json;
  }

  private static JsonObject writeProperties(
      final GameProperties properties, final GameRefResolver refs) {
    final JsonObject json = new JsonObject();
    properties
        .getConstantPropertiesByName()
        .forEach((name, value) -> json.add(name, PropertyValues.write(value, refs)));
    return json;
  }

  /** A trigger can use what a condition counted long after the condition was tested. */
  private static JsonArray writeEachMultiples(final GameData data, final GameRefResolver refs) {
    final JsonArray array = new JsonArray();
    data.getPlayerList().getPlayers().stream()
        .flatMap(player -> player.getAttachments().values().stream())
        .forEach(
            attachment -> {
              if (attachment instanceof AbstractRulesAttachment condition
                  && condition.getCountEach()) {
                final JsonObject json = new JsonObject();
                json.add("condition", refs.writeRef(condition));
                json.addProperty("multiple", condition.getEachMultiple());
                array.add(json);
              }
            });
    return array;
  }

  static void read(final JsonObject json, final GameRefResolver refs) throws IOException {
    final GameData data = refs.getData();
    try (GameData.Unlocker ignored = data.acquireWriteLock()) {
      readSequence(json, data.getSequence());
      readProperties(json.getAsJsonObject("properties"), data.getProperties(), refs);
      for (final JsonElement element : json.getAsJsonArray("eachMultiples")) {
        final JsonObject each = element.getAsJsonObject();
        ((AbstractRulesAttachment) refs.readRef(each.getAsJsonObject("condition")))
            .setEachMultiple(JsonValues.toInt(each.get("multiple")));
      }
    }
  }

  private static void readSequence(final JsonObject json, final GameSequence sequence)
      throws IOException {
    final JsonArray runCounts = json.getAsJsonArray("runCounts");
    final JsonArray maxRunCounts = json.getAsJsonArray("maxRunCounts");
    final int stepIndex = JsonValues.toInt(json.get("stepIndex"));
    if (runCounts.size() != sequence.size()
        || maxRunCounts.size() != sequence.size()
        || !JsonValues.toText(json.get("stepName")).equals(sequence.getStep(stepIndex).getName())) {
      throw new IOException("The map has other steps than when the game was started");
    }
    sequence.setRound(JsonValues.toInt(json.get("round")));
    sequence.setStepIndex(stepIndex);
    for (int i = 0; i < sequence.size(); i++) {
      sequence.getStep(i).setRunCount(JsonValues.toInt(runCounts.get(i)));
      sequence.getStep(i).setMaxRunCount(JsonValues.toInt(maxRunCounts.get(i)));
    }
  }

  private static void readProperties(
      final JsonObject json, final GameProperties properties, final GameRefResolver refs) {
    final Map<String, Object> oldValues = properties.getConstantPropertiesByName();
    oldValues.keySet().stream()
        .filter(name -> !json.has(name))
        .forEach(name -> properties.set(name, null));
    for (final Map.Entry<String, JsonElement> property : json.entrySet()) {
      final Object value = PropertyValues.read(property.getValue(), refs);
      if (!Objects.equals(value, oldValues.get(property.getKey()))) {
        properties.set(property.getKey(), value);
      }
    }
  }
}
