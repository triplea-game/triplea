package games.strategy.engine.data.properties;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GamePropertyNamesTest {
  @Test
  void englishDisplayNamesAreThePropertyNames() {
    GamePropertyNames.KEYS
        .keySet()
        .forEach(name -> assertThat(GamePropertyNames.getDisplayName(name)).isEqualTo(name));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "Germans bid",
        "Axis Economic Victory",
        "Axis Total Victory VCs",
        "Axis Honorable Victory VCs",
        "A property that only one map has"
      })
  void namesWithPartsFromTheMapStayTheSameInEnglish(final String name) {
    assertThat(GamePropertyNames.getDisplayName(name)).isEqualTo(name);
  }
}
