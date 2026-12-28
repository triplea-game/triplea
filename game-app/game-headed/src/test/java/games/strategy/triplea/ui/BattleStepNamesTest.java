package games.strategy.triplea.ui;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.Language;
import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class BattleStepNamesTest {
  private final Locale systemLocale = Locale.getDefault();

  @AfterEach
  void restoreLanguage() {
    I18n.setLanguage(Language.ENGLISH);
    Locale.setDefault(systemLocale);
  }

  /** Literals, so that a renamed step of the server fails here: its translation needs a look. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "Air Battle",
        "Defender Launches Interceptors",
        "Attackers Fire",
        "Defenders Fire",
        "Attackers Withdraw?",
        "Defenders Withdraw?",
        "Strategic bombing raid",
        "Air attack non subs",
        "Air defend non subs",
        "Land Paratroopers",
        "Remove bombardment casualties",
        "Remove casualties",
        "Remove sneak attack casualties",
        "Remove unescorted transports",
        "Submerge subs against only air units",
        "Germans fire",
        "Germans units fire",
        "Germans first strike units fire",
        "Germans air vs non subs fire",
        "Germans naval bombardment fire",
        "Germans select casualties",
        "Germans select units casualties",
        "Germans notify casualties",
        "Germans notify first strike units casualties",
        "Germans submerge subs?",
        "Germans withdraw subs?",
        "Germans withdraw?"
      })
  void stepsOfTheServerStayTheSameInEnglishAndAreTranslated(final String step) {
    assertThat(BattleStepNames.getDisplayName(step)).isEqualTo(step);

    I18n.setLanguage(Language.GERMAN);

    assertThat(BattleStepNames.getDisplayName(step)).isNotEqualTo(step);
  }

  @Test
  void doesNotTranslateThePlayer() {
    I18n.setLanguage(Language.GERMAN);

    assertThat(BattleStepNames.getDisplayName("Germans fire")).contains("Germans");
  }

  @Test
  void unknownStepsStayAsTheyAre() {
    I18n.setLanguage(Language.GERMAN);

    assertThat(BattleStepNames.getDisplayName("A step that nobody knows"))
        .isEqualTo("A step that nobody knows");
  }
}
