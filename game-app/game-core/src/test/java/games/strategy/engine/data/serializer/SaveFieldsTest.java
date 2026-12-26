package games.strategy.engine.data.serializer;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.gson.JsonParser;
import games.strategy.triplea.xml.TestMapGameData;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SaveFieldsTest {
  private final GameRefResolver refs = new GameRefResolver(TestMapGameData.REVISED.getGameData());

  /** Returns an object with one field, "x". */
  private SaveFields withX(final String value) {
    return new SaveFields(JsonParser.parseString("{\"x\":" + value + "}").getAsJsonObject(), refs);
  }

  @ParameterizedTest
  @ValueSource(strings = {"1", "[\"a\"]", "null"})
  void otherValueThanTextIsRefused(final String value) {
    assertThatThrownBy(() -> withX(value).string("x")).isInstanceOf(RuntimeException.class);
  }
}
