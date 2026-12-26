package games.strategy.engine.framework;

import com.google.common.base.Strings;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.Nullable;

/**
 * Shared constants and detection for the experimental text (JSONL) save format.
 *
 * <p>Layout of an (uncompressed) text save — one record per line:
 *
 * <pre>
 *   TRIPLEA-JSONL v1                                &lt;- sentinel (not JSON)
 *   {"section":"header","gameName":..,"engineVersion":..}
 *   {"section":"start","map":..,"units":..,"options":..}
 *   {"node":..} or {"change":..}                    &lt;- the history, see HistoryRecords
 *   {"section":"progress","round":..,"properties":..}
 *   {"section":"hashes","fields":{"Unit.hits":..}}
 *   {"section":"delegate","name":..,"displayName":..,"type":..,"state":STATE}
 *   {"section":"end"}
 * </pre>
 *
 * <p>{@code start} says how the game started. It doesn't hold the map, but its name and a hash of
 * the game's XML file. {@code progress} has the values that change without being in the history.
 * {@code hashes} tells whether loading gives the same game again, see {@link GameHashRecord}. A
 * game that can't be rebuilt from these is saved in the binary format.
 *
 * <p>STATE, for a delegate and for any state nested inside it, is one of:
 *
 * <pre>
 *   {"encoding":"text","type":..,"state":{..}}        &lt;- written by a TextSaver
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

  /**
   * Increase this only for a change that older versions must not try to read. A new field needs no
   * increase: readers ignore fields they don't know, and use a default for missing ones.
   */
  private static final int MAJOR_VERSION = 1;

  static final String SENTINEL = "TRIPLEA-JSONL v" + MAJOR_VERSION;

  private static final Pattern SENTINEL_PATTERN = Pattern.compile("TRIPLEA-JSONL v(\\d{1,9})");

  static final String SECTION = "section";
  static final String SECTION_HEADER = "header";
  static final String SECTION_START = "start";
  static final String SECTION_PROGRESS = "progress";
  static final String SECTION_HASHES = "hashes";
  static final String SECTION_DELEGATE = "delegate";
  static final String SECTION_END = "end";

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

  /** Fails unless {@code firstLine} is the sentinel of a version that this reader supports. */
  static void checkSentinel(final @Nullable String firstLine) throws IOException {
    final Matcher matcher = SENTINEL_PATTERN.matcher(Strings.nullToEmpty(firstLine));
    if (!matcher.matches()) {
      throw new IOException("Not a text-format save; unexpected sentinel: " + firstLine);
    }
    if (Integer.parseInt(matcher.group(1)) > MAJOR_VERSION) {
      throw new NewerSaveFormatException();
    }
  }

  static JsonObject endMarker() {
    final JsonObject json = new JsonObject();
    json.addProperty(SECTION, SECTION_END);
    return json;
  }
}
