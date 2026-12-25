package games.strategy.engine.framework;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;

/**
 * Shared constants and detection for the experimental text (JSONL) save format.
 *
 * <p>Layout of an (uncompressed) text save — one record per line:
 *
 * <pre>
 *   TRIPLEA-JSONL v1                                     &lt;- sentinel (not JSON)
 *   {"section":"header","gameName":..,"engineVersion":..}
 *   {"section":"gameData","encoding":"java","bytes":..}  &lt;- whole GameData graph, Java blob
 *   {"section":"delegate","name":..,"displayName":..,"type":..,"state":STATE}
 *   {"section":"end"}
 * </pre>
 *
 * <p>STATE, for a delegate and for any state nested inside it, is one of:
 *
 * <pre>
 *   {"encoding":"text","type":..,"state":{..}}        &lt;- written by a TextSaver
 *   {"encoding":"java","bytes":..}                    &lt;- Java blob; game entities are references
 *   {"encoding":"none"}                               &lt;- null
 * </pre>
 *
 * <p>Each {@code type} is a label, looked up in {@link TextGameDataDelegates} for a delegate and in
 * {@code SaverRegistry} for a state. A label that is not there is refused.
 *
 * <p>Both text and legacy saves are GZIP-wrapped. A legacy save's first decompressed bytes are the
 * Java serialization magic {@code 0xAC 0xED}; a text save begins with the ASCII sentinel. {@link
 * #startsWithSentinel(byte[])} distinguishes them so reads need no configuration.
 */
final class TextGameDataFormat {

  // serializeNulls so an explicit JSON null (e.g. a null collection distinct from empty) survives
  // the round-trip instead of being dropped from the record.
  static final Gson GSON = new GsonBuilder().serializeNulls().create();

  static final String SENTINEL = "TRIPLEA-JSONL v1";

  static final String SECTION_HEADER = "header";
  static final String SECTION_GAME_DATA = "gameData";
  static final String SECTION_DELEGATE = "delegate";
  static final String SECTION_END = "end";

  static final String ENCODING_JAVA = "java";

  private static final byte[] SENTINEL_PREFIX =
      SENTINEL.substring(0, 8).getBytes(StandardCharsets.UTF_8);

  private TextGameDataFormat() {}

  /** True if {@code prefix} (the first decompressed bytes) begins the text-format sentinel. */
  static boolean startsWithSentinel(final byte[] prefix) {
    if (prefix.length < SENTINEL_PREFIX.length) {
      return false;
    }
    for (int i = 0; i < SENTINEL_PREFIX.length; i++) {
      if (prefix[i] != SENTINEL_PREFIX[i]) {
        return false;
      }
    }
    return true;
  }

  static JsonObject endMarker() {
    final JsonObject json = new JsonObject();
    json.addProperty("section", SECTION_END);
    return json;
  }
}
