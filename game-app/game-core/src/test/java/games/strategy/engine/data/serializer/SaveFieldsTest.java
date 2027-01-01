package games.strategy.engine.data.serializer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.gson.JsonParser;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.Die.DieType;
import games.strategy.triplea.xml.TestMapGameData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SaveFieldsTest {
  private final GameRefResolver refs = new GameRefResolver(TestMapGameData.REVISED.getGameData());

  /** Returns an object with one field, "x". */
  private SaveFields withX(final String value) {
    return new SaveFields(JsonParser.parseString("{\"x\":" + value + "}").getAsJsonObject(), refs);
  }

  @Test
  void numberIncludesBothEndsOfItsRange() {
    assertThat(withX("-1").number("x", -1, 3)).isEqualTo(-1);
    assertThat(withX("3").number("x", -1, 3)).isEqualTo(3);
  }

  @ParameterizedTest
  @ValueSource(strings = {"-2", "4", "1.5", "4294967296", "1e1000000000", "\"1\"", "true", "null"})
  void otherValueThanWholeNumberInRangeIsRefused(final String value) {
    assertThatThrownBy(() -> withX(value).number("x", -1, 3)).isInstanceOf(RuntimeException.class);
  }

  @Test
  void decimalKeepsAllDigits() {
    final SaveFields fields = new SaveFields(refs);
    fields.put("x", 1.0 / 3);

    assertThat(withX(fields.json().get("x").toString()).decimal("x")).isEqualTo(1.0 / 3);
  }

  @ParameterizedTest
  @ValueSource(strings = {"\"-0.5\"", "\"1e999\"", "\"1e1000000000\"", "\"NaN\"", "0.5", "null"})
  void otherValueThanFiniteDecimalIsRefused(final String value) {
    assertThatThrownBy(() -> withX(value).decimal("x")).isInstanceOf(RuntimeException.class);
  }

  @ParameterizedTest
  @ValueSource(strings = {"1", "\"true\"", "null"})
  void otherValueThanFlagIsRefused(final String value) {
    assertThatThrownBy(() -> withX(value).flag("x")).isInstanceOf(RuntimeException.class);
  }

  @ParameterizedTest
  @ValueSource(strings = {"1", "[\"a\"]", "null"})
  void otherValueThanTextIsRefused(final String value) {
    assertThatThrownBy(() -> withX(value).string("x")).isInstanceOf(RuntimeException.class);
  }

  @Test
  void unknownConstantIsRefused() {
    assertThat(withX("\"HIT\"").constant("x", DieType.class)).isEqualTo(DieType.HIT);
    assertThatThrownBy(() -> withX("\"hit\"").constant("x", DieType.class))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void entityOfAnotherTypeIsRefused() {
    final SaveFields germany = withX("{\"kind\":\"TERRITORY\",\"id\":\"Germany\"}");

    assertThat(germany.entity("x", Territory.class).getName()).isEqualTo("Germany");
    assertThatThrownBy(() -> germany.entity("x", Unit.class))
        .isInstanceOf(ClassCastException.class);
  }

  @Test
  void nullIsReadOnlyWhereItIsAskedFor() {
    final SaveFields fields = withX("null");

    assertThat(fields.<String>orNull("x", fields::string)).isNull();
    assertThatThrownBy(() -> fields.orNull("y", fields::string))
        .hasMessageStartingWith("No 'y' in");
  }
}
