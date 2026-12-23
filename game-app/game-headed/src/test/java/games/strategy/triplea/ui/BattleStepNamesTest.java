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

  @ParameterizedTest
  @ValueSource(
      strings = {
        "Air Battle",
        "Attackers Withdraw?",
        "Strategic bombing raid",
        "Remove casualties",
        "Remove sneak attack casualties",
        "Land Paratroopers",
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
        "Germans withdraw?",
        "A step that nobody knows"
      })
  void englishNamesAreThoseOfTheServer(final String step) {
    assertThat(BattleStepNames.getDisplayName(step)).isEqualTo(step);
  }

  @Test
  void translatesTheStepButNotThePlayer() {
    I18n.setLanguage(Language.GERMAN);

    assertThat(BattleStepNames.getDisplayName("Germans fire")).contains("Germans");
    assertThat(BattleStepNames.getDisplayName("Germans fire")).isNotEqualTo("Germans fire");
    assertThat(BattleStepNames.getDisplayName("Remove casualties"))
        .isNotEqualTo("Remove casualties");
  }
}
