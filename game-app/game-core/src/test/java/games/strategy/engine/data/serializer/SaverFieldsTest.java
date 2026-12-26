package games.strategy.engine.data.serializer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.stream.Stream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Checks, for every registered saver, that a save from a version with fewer or more fields can be
 * read.
 */
class SaverFieldsTest {

  private final GameRefResolver refs = new GameRefResolver(TestMapGameData.REVISED.getGameData());

  static Stream<Named<TextSaver<?>>> savers() {
    return SaverRegistry.all().stream().map(saver -> Named.of(saver.label(), saver));
  }

  @ParameterizedTest
  @MethodSource("savers")
  void missingFieldIsReadAsInNewObject(final TextSaver<Object> saver) {
    final JsonObject defaults = SaverSupport.defaultFields(saver, refs);
    assertThat(defaults.keySet()).isNotEmpty();
    final JsonObject changed = changePrimitives(defaults);

    for (final String field : defaults.keySet().stream().filter(saver::hasDefault).toList()) {
      final JsonObject incomplete = changed.deepCopy();
      incomplete.remove(field);
      final JsonObject expected = changed.deepCopy();
      expected.add(field, defaults.get(field));

      assertThat(readAndWrite(saver, incomplete))
          .as("saved without %s", field)
          .isEqualTo(GameDataOracle.normalizeBlobs(expected, refs));
    }
  }

  @ParameterizedTest
  @MethodSource("savers")
  void missingFieldWithoutDefaultIsRefused(final TextSaver<Object> saver) {
    final JsonObject complete = SaverSupport.defaultFields(saver, refs);

    for (final String field :
        complete.keySet().stream().filter(name -> !saver.hasDefault(name)).toList()) {
      final JsonObject incomplete = complete.deepCopy();
      incomplete.remove(field);

      assertThatThrownBy(() -> readAndWrite(saver, incomplete))
          .as("saved without %s", field)
          .isInstanceOf(JsonParseException.class)
          .hasMessageContaining("'" + field + "'");
    }
  }

  @ParameterizedTest
  @MethodSource("savers")
  void unknownFieldIsIgnored(final TextSaver<Object> saver) {
    final JsonObject known = changePrimitives(SaverSupport.defaultFields(saver, refs));
    final JsonObject withUnknown = known.deepCopy();
    withUnknown.addProperty("fieldOfLaterVersion", 1);

    assertThat(readAndWrite(saver, withUnknown))
        .isEqualTo(GameDataOracle.normalizeBlobs(known, refs));
  }

  /** Gives flags and numbers another value, so that they can be told apart from the defaults. */
  private static JsonObject changePrimitives(final JsonObject fields) {
    final JsonObject changed = new JsonObject();
    fields.entrySet().forEach(e -> changed.add(e.getKey(), changeIfPrimitive(e.getValue())));
    return changed;
  }

  private static JsonElement changeIfPrimitive(final JsonElement value) {
    if (value instanceof JsonPrimitive primitive) {
      if (primitive.isBoolean()) {
        return new JsonPrimitive(!primitive.getAsBoolean());
      }
      if (primitive.isNumber()) {
        return new JsonPrimitive(primitive.getAsInt() + 1);
      }
    }
    return value;
  }

  private JsonObject readAndWrite(final TextSaver<Object> saver, final JsonObject state) {
    final JsonObject record = new JsonObject();
    record.addProperty("encoding", "text");
    record.addProperty("type", saver.label());
    record.add("state", state);
    final Object read = SaverSupport.readNested(record, refs);
    return GameDataOracle.normalizeBlobs(saver.write(read, refs), refs);
  }

  /** Gson reads the text "yes" as false, and the number 4294967303 as 7. */
  @ParameterizedTest
  @MethodSource("savers")
  void misreadableFlagOrNumberIsRefused(final TextSaver<Object> saver) {
    final JsonObject complete = SaverSupport.defaultFields(saver, refs);

    for (final String field : complete.keySet()) {
      if (complete.get(field) instanceof JsonPrimitive value && !value.isString()) {
        final JsonObject damaged = complete.deepCopy();
        damaged.add(
            field, value.isBoolean() ? new JsonPrimitive("yes") : new JsonPrimitive(4294967303L));

        assertThatThrownBy(() -> readAndWrite(saver, damaged))
            .as("%s of %s", damaged.get(field), field)
            .isInstanceOfAny(JsonParseException.class, ArithmeticException.class);
      }
    }
  }
}
