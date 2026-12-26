package games.strategy.engine.data.serializer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GameData;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.engine.framework.GameDataManager;
import java.io.Serializable;
import java.util.Map;
import java.util.Optional;
import org.triplea.io.IoUtils;

/**
 * The verification gate for the text save format: proves that serializing then deserializing
 * reconstructs equal state. There is no {@code equals} over the {@code GameData} graph, so the
 * oracle uses the serializer under test as its own comparator — two states are "equal" when they
 * serialize to identical JSON.
 *
 * <p>Every text-save unit (a {@link TextSaver} for one state/Change/component class) is expected to
 * pass {@link #assertStateRoundTrips} for its type, and to leave {@link #assertReconstructs} green
 * for a full save that exercises it.
 */
public final class GameDataOracle {

  private GameDataOracle() {}

  /**
   * Asserts that {@code saver} round-trips {@code state}: write → read → write must produce
   * identical JSON. This is the primary per-unit gate and needs no save-file plumbing.
   */
  public static <T> void assertStateRoundTrips(
      final TextSaver<T> saver, final T state, final GameData data) {
    final GameRefResolver refs = new GameRefResolver(data);
    final JsonObject first = saver.write(state, refs);
    final T reread = saver.read(deepCopy(first), refs);
    final JsonObject second = saver.write(reread, refs);
    final JsonObject firstNorm = normalizeBlobs(first, refs);
    final JsonObject secondNorm = normalizeBlobs(second, refs);
    if (!firstNorm.equals(secondNorm)) {
      throw new AssertionError(
          "TextSaver round-trip mismatch for "
              + state.getClass().getName()
              + "\n  first write:  "
              + firstNorm
              + "\n  second write: "
              + secondNorm);
    }
  }

  /**
   * Replaces the state of every delegate with what is read from its text. The rest of the game
   * stays, so this needs no installed map.
   */
  public static void readDelegatesFromText(final GameData data) {
    final GameRefResolver refs = new GameRefResolver(data);
    for (final IDelegate delegate : data.getDelegates()) {
      final String text = SaverSupport.writeNested(delegate.saveState(), refs).toString();
      delegate.loadState(
          SaverSupport.readNested(JsonParser.parseString(text).getAsJsonObject(), refs));
    }
  }

  /**
   * Saves {@code original} through the full text pipeline, reloads it, and asserts the
   * reconstruction matches: same game name, same delegate set, and — for every delegate whose state
   * is written natively as text — identical serialized state. Delegates still written as legacy
   * blobs round-trip through Java serialization and are not re-compared here. Returns the reloaded
   * game for further assertions.
   */
  public static GameData assertReconstructs(final GameData original) {
    final GameData reloaded;
    try {
      final byte[] bytes = IoUtils.writeToMemory(os -> GameDataManager.saveGameText(os, original));
      reloaded =
          IoUtils.readFromMemory(bytes, GameDataManager::loadGame)
              .orElseThrow(() -> new AssertionError("Text save failed to reload"));
    } catch (final Exception e) {
      throw new AssertionError("Text save/load round-trip threw", e);
    }

    assertEquals("gameName", original.getGameName(), reloaded.getGameName());

    final GameRefResolver originalRefs = new GameRefResolver(original);
    final GameRefResolver reloadedRefs = new GameRefResolver(reloaded);
    for (final IDelegate originalDelegate : original.getDelegates()) {
      final IDelegate reloadedDelegate = reloaded.getDelegate(originalDelegate.getName());
      if (reloadedDelegate == null) {
        throw new AssertionError("Delegate missing after reload: " + originalDelegate.getName());
      }
      assertTextStateEqual(originalDelegate, reloadedDelegate, originalRefs, reloadedRefs);
    }
    return reloaded;
  }

  private static void assertTextStateEqual(
      final IDelegate original,
      final IDelegate reloaded,
      final GameRefResolver originalRefs,
      final GameRefResolver reloadedRefs) {
    final Serializable originalState = original.saveState();
    if (originalState == null) {
      return;
    }
    final Optional<TextSaver<Object>> saver = SaverRegistry.forInstance(originalState);
    if (saver.isEmpty()) {
      return; // legacy blob delegate; Java serialization is trusted for round-trip.
    }
    final JsonObject expected =
        normalizeBlobs(saver.get().write(originalState, originalRefs), originalRefs);
    final JsonObject actual =
        normalizeBlobs(saver.get().write(reloaded.saveState(), reloadedRefs), reloadedRefs);
    if (!expected.equals(actual)) {
      throw new AssertionError(
          "Delegate state mismatch after reload for '"
              + original.getName()
              + "' ("
              + originalState.getClass().getName()
              + ")\n  expected: "
              + expected
              + "\n  actual:   "
              + actual);
    }
  }

  private static JsonObject deepCopy(final JsonObject json) {
    return json.deepCopy();
  }

  /**
   * Returns a copy of {@code json} with every {@code encoding:"java"} blob rewritten to its
   * post-deserialization form (deserialize then re-serialize). Java serialization is not a fixpoint
   * for empty hash collections (a fresh {@code HashSet} serializes with capacity 16, but the
   * deserialized-then-reserialized form uses a minimal capacity), so raw blob bytes differ across a
   * round trip even when the data is identical. Normalizing both sides removes that incidental
   * difference while still exposing any real change (a dropped field, a changed value).
   */
  static JsonObject normalizeBlobs(final JsonObject json, final GameRefResolver refs) {
    return normalizeElement(json, refs).getAsJsonObject();
  }

  private static JsonElement normalizeElement(
      final JsonElement element, final GameRefResolver refs) {
    if (element.isJsonObject()) {
      final JsonObject object = element.getAsJsonObject();
      final JsonObject result = new JsonObject();
      for (final Map.Entry<String, JsonElement> member : object.entrySet()) {
        if ("bytes".equals(member.getKey())
            && object.has("encoding")
            && "java".equals(object.get("encoding").getAsString())) {
          final Object value = SaverSupport.fromBlob(member.getValue().getAsString(), refs);
          result.addProperty("bytes", SaverSupport.toBlob((Serializable) value, refs));
        } else {
          result.add(member.getKey(), normalizeElement(member.getValue(), refs));
        }
      }
      return result;
    }
    if (element.isJsonArray()) {
      final JsonArray array = new JsonArray();
      for (final JsonElement child : element.getAsJsonArray()) {
        array.add(normalizeElement(child, refs));
      }
      return array;
    }
    return element;
  }

  private static void assertEquals(final String field, final Object expected, final Object actual) {
    if (expected == null ? actual != null : !expected.equals(actual)) {
      throw new AssertionError(field + " mismatch: expected " + expected + " but was " + actual);
    }
  }
}
