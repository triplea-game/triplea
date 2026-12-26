package games.strategy.engine.framework;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.framework.startup.ui.PlayerTypes;
import games.strategy.triplea.delegate.battle.BattleDelegate;
import java.util.Locale;
import javax.swing.UIManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class I18nTest {
  private final Locale systemDisplayLocale = Locale.getDefault(Locale.Category.DISPLAY);
  private final Locale systemFormatLocale = Locale.getDefault(Locale.Category.FORMAT);
  private final Locale systemLocale = Locale.getDefault();

  @BeforeEach
  void useGermanSystem() {
    Locale.setDefault(Locale.GERMANY);
  }

  @AfterEach
  void restoreLocale() {
    I18n.setLanguage(Language.ENGLISH);
    Locale.setDefault(systemLocale);
    Locale.setDefault(Locale.Category.DISPLAY, systemDisplayLocale);
    Locale.setDefault(Locale.Category.FORMAT, systemFormatLocale);
  }

  @Test
  void textsAreEnglishByDefaultOnGermanSystem() {
    assertThat(I18n.text("startup.MainPanel.btn.Quit.Lbl")).isEqualTo("Quit");
  }

  @Test
  void textsFollowTheChosenLanguage() {
    I18n.setLanguage(Language.GERMAN);
    assertThat(I18n.text("startup.MainPanel.btn.Quit.Lbl")).isEqualTo("Beenden");
    I18n.setLanguage(Language.FRENCH);
    assertThat(I18n.text("startup.MainPanel.btn.Quit.Lbl")).isEqualTo("Quitter");
    I18n.setLanguage(Language.ITALIAN);
    assertThat(I18n.text("startup.MainPanel.btn.Quit.Lbl")).isEqualTo("Esci");
  }

  @Test
  void missingTranslationFallsBackToEnglish() {
    I18n.setLanguage(Language.GERMAN);
    assertThat(I18n.text("i18nTest.onlyEnglish")).isEqualTo("English text");
    assertThat(I18n.text("i18nTest.translated", 3)).isEqualTo("3 Einheiten");
  }

  @Test
  void textWithoutArgumentsKeepsPercentSigns() {
    assertThat(I18n.text("i18nTest.percent")).isEqualTo("100% sure");
  }

  @Test
  void swingTextsFollowTheChosenLanguageButNumbersStayEnglish() {
    I18n.setLanguage(Language.FRENCH);
    assertThat(UIManager.getString("OptionPane.cancelButtonText", Locale.getDefault()))
        .isEqualTo("Annuler");
    assertThat(String.format("%.1f", 1.5)).isEqualTo("1.5");
  }

  @Test
  void playerTypeLabelStaysEnglishForSavesAndOtherPlayers() {
    I18n.setLanguage(Language.GERMAN);
    assertThat(PlayerTypes.PRO_AI.getLabel()).isEqualTo("Hard (AI)");
    assertThat(PlayerTypes.PRO_AI).hasToString("Schwer (KI)");
    assertThat(PlayerTypes.getDisplayName("Unknown type")).isEqualTo("Unknown type");
  }

  /** An AI ignores only the message that another battle comes first, and knows it by its start. */
  @ParameterizedTest
  @EnumSource
  void startOfMustCompleteBattleDiffersFromMustFinishBattle(final Language language) {
    I18n.setLanguage(language);
    assertThat(
            BattleDelegate.isBattleDependencyErrorMessage(
                I18n.text("rules.BattleDelegate.mustFinishBattle")))
        .isFalse();
  }
}
