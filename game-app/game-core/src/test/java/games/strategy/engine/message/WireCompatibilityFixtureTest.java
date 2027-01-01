package games.strategy.engine.message;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.annotations.JsonAdapter;
import games.strategy.engine.message.json.MessageFrames;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.commons.lang3.reflect.FieldUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.triplea.http.client.web.socket.messages.MessageType;

/**
 * Compatibility guard for the wire format: every stored fixture is a payload that a released client
 * version put on the wire, and it must still deserialize into its current class and re-serialize as
 * a superset of the stored JSON. Additive-optional evolution stays green (new fields simply appear
 * as extra members on the round-trip); removing, renaming, retyping, or
 * reordering-into-a-different-shape a field goes red, because the stored member can no longer be
 * reproduced.
 *
 * <p>So deleting an example gives up a guarantee. See {@code docs/development/networking.md} for
 * how to change a message and how to add an example.
 */
class WireCompatibilityFixtureTest {
  private static final String FIXTURES_DIR = "/wire-compatibility/fixtures";
  private static final Gson gson = new Gson();
  private static final List<GameMessageType<?>> messageTypes = WireMessageTypes.findAll();

  @ParameterizedTest(name = "{0}")
  @MethodSource("fixtureNames")
  @DisplayName("stored wire payload still deserializes and round-trips as a superset")
  void fixtureRoundTrips(final String fixtureName) throws Exception {
    final JsonObject fixture = readFixture(fixtureName);
    final Class<?> payloadType = payloadType(fixture.get("type").getAsString());
    final JsonElement storedPayload = fixture.get("payload");

    final Object deserialized = gson.fromJson(storedPayload, payloadType);
    assertThat(
        fixtureName + ": stored payload must deserialize into " + payloadType.getName(),
        deserialized,
        is(notNullValue()));

    final JsonElement roundTripped = gson.toJsonTree(deserialized);
    final Optional<String> missingMember = firstMissingMember(storedPayload, roundTripped, "$");
    assertThat(
        fixtureName
            + ": every field in the stored payload must survive deserialize+serialize into the"
            + " current class"
            + missingMember.map(where -> " — lost or changed at " + where).orElse(""),
        missingMember.isEmpty(),
        is(true));
  }

  /** A message or a frame is named by its label, and any other value type by its class. */
  private static Class<?> payloadType(final String type) throws Exception {
    for (final MessageType<?> messageType : messageTypes) {
      if (messageType.getMessageTypeId().equals(type)) {
        return messageType.getPayloadType();
      }
    }
    return MessageFrames.TYPES_BY_LABEL.containsKey(type)
        ? MessageFrames.TYPES_BY_LABEL.get(type)
        : Class.forName(type);
  }

  @Test
  @DisplayName("every message and frame has a fixture, so that its form cannot change unnoticed")
  void everyMessageAndFrameHasFixture() {
    final Set<String> typesWithFixture =
        fixtureNames()
            .map(name -> readFixture(name).get("type").getAsString())
            .collect(Collectors.toSet());

    final Set<String> typesWithoutFixture =
        Stream.concat(
                messageTypes.stream().map(MessageType::getMessageTypeId),
                MessageFrames.TYPES_BY_LABEL.keySet().stream())
            .filter(label -> !typesWithFixture.contains(label))
            .collect(Collectors.toSet());

    assertThat("add a fixture for each of these", typesWithoutFixture, is(Set.of()));
  }

  @Test
  @DisplayName(
      "every field has a value in some fixture, as a field without one can change unnoticed")
  void everyFieldHasValueInSomeFixture() throws Exception {
    final Set<Field> fields = new HashSet<>();
    final Set<Field> fieldsWithValue = new HashSet<>();
    for (final String fixtureName : fixtureNames().toList()) {
      final JsonObject fixture = readFixture(fixtureName);
      final Class<?> payloadType = payloadType(fixture.get("type").getAsString());
      final JsonElement payload = fixture.get("payload");
      collectFields(
          gson.fromJson(payload, payloadType), payload.toString(), fields, fieldsWithValue);
    }

    fields.removeAll(fieldsWithValue);
    assertThat("add a value for each of these to a fixture", fields, is(Set.of()));
  }

  private static void collectFields(
      final Object value,
      final String storedPayload,
      final Set<Field> fields,
      final Set<Field> fieldsWithValue)
      throws IllegalAccessException {
    if (value instanceof Map<?, ?> map) {
      collectFields(map.values(), storedPayload, fields, fieldsWithValue);
    } else if (value instanceof Collection<?> collection) {
      for (final Object element : collection) {
        collectFields(element, storedPayload, fields, fieldsWithValue);
      }
    } else if (value.getClass().getName().matches("(games|org\\.triplea)\\..*")
        && !value.getClass().isEnum()
        // eg: SavedJson, which is written like the part of a save that it holds
        && !value.getClass().isAnnotationPresent(JsonAdapter.class)) {
      for (final Field field : FieldUtils.getAllFieldsList(value.getClass())) {
        if (Modifier.isStatic(field.getModifiers()) || Modifier.isTransient(field.getModifiers())) {
          continue;
        }
        field.setAccessible(true);
        fields.add(field);
        final Object fieldValue = field.get(value);
        if (storedPayload.contains("\"" + field.getName() + "\":")
            && !List.of("null", "[]", "{}").contains(gson.toJson(fieldValue))) {
          fieldsWithValue.add(field);
          collectFields(fieldValue, storedPayload, fields, fieldsWithValue);
        }
      }
    }
  }

  static Stream<String> fixtureNames() {
    final URL dirUrl = WireCompatibilityFixtureTest.class.getResource(FIXTURES_DIR);
    try (Stream<Path> files = Files.list(Path.of(dirUrl.toURI()))) {
      return files.map(path -> path.getFileName().toString()).toList().stream();
    } catch (final IOException | URISyntaxException e) {
      throw new IllegalStateException("Cannot list the fixtures", e);
    }
  }

  static JsonObject readFixture(final String fixtureName) {
    try (InputStream in =
        WireCompatibilityFixtureTest.class.getResourceAsStream(FIXTURES_DIR + "/" + fixtureName)) {
      return gson.fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), JsonObject.class);
    } catch (final IOException e) {
      throw new UncheckedIOException("Failed to read fixture " + fixtureName, e);
    }
  }

  static List<String> readResourceLines(final String resource) {
    try (InputStream in = WireCompatibilityFixtureTest.class.getResourceAsStream(resource);
        BufferedReader reader =
            new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
      return reader.lines().collect(Collectors.toList());
    } catch (final IOException e) {
      throw new UncheckedIOException("Failed to read resource " + resource, e);
    }
  }

  /**
   * Returns the path of the first member of {@code expected} that is absent or differs in {@code
   * actual}, or empty when {@code actual} reproduces every member of {@code expected}. Extra
   * members in {@code actual} are ignored, which is what lets additive-optional field growth stay
   * compatible.
   */
  private static Optional<String> firstMissingMember(
      final JsonElement expected, final JsonElement actual, final String path) {
    if (expected.isJsonObject()) {
      if (!actual.isJsonObject()) {
        return Optional.of(path);
      }
      final JsonObject actualObject = actual.getAsJsonObject();
      for (final Map.Entry<String, JsonElement> member : expected.getAsJsonObject().entrySet()) {
        if (!actualObject.has(member.getKey())) {
          return Optional.of(path + "." + member.getKey());
        }
        final Optional<String> nested =
            firstMissingMember(
                member.getValue(), actualObject.get(member.getKey()), path + "." + member.getKey());
        if (nested.isPresent()) {
          return nested;
        }
      }
      return Optional.empty();
    }
    if (expected.isJsonArray()) {
      if (!actual.isJsonArray()
          || actual.getAsJsonArray().size() != expected.getAsJsonArray().size()) {
        return Optional.of(path);
      }
      final JsonArray expectedArray = expected.getAsJsonArray();
      final JsonArray actualArray = actual.getAsJsonArray();
      for (int i = 0; i < expectedArray.size(); i++) {
        final Optional<String> nested =
            firstMissingMember(expectedArray.get(i), actualArray.get(i), path + "[" + i + "]");
        if (nested.isPresent()) {
          return nested;
        }
      }
      return Optional.empty();
    }
    return expected.equals(actual) ? Optional.empty() : Optional.of(path);
  }
}
