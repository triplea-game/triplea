package games.strategy.engine.data.properties;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.Language;
import games.strategy.triplea.Constants;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GamePropertyNamesTest {
  private final Locale systemLocale = Locale.getDefault();

  @AfterEach
  void restoreLanguage() {
    I18n.setLanguage(Language.ENGLISH);
    Locale.setDefault(systemLocale);
  }

  @Test
  void eachTextBelongsToThePropertyThatItNames() throws IllegalAccessException {
    final List<Object> constants = new ArrayList<>();
    for (final Field field : Constants.class.getFields()) {
      constants.add(field.get(null));
    }
    final List<String> keys =
        ResourceBundle.getBundle("i18n.settings", Locale.ROOT).keySet().stream()
            .filter(key -> key.startsWith("settings.GameProperty."))
            .toList();

    assertThat(keys).isNotEmpty();
    for (final String key : keys) {
      final String englishText = I18n.text(key);
      assertThat(constants).as(key).contains(englishText);
      assertThat(GamePropertyNames.getKey(englishText)).isEqualTo(key);
    }
  }

  @Test
  void translatesAPropertyThatTheEngineKnows() {
    I18n.setLanguage(Language.GERMAN);

    assertThat(GamePropertyNames.getDisplayName(Constants.USE_POLITICS))
        .isEqualTo("Politik verwenden");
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
