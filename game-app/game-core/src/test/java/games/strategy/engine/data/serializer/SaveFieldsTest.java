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
