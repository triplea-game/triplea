package games.strategy.engine.framework;

import java.util.Locale;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.jetbrains.annotations.NonNls;

/**
 * The languages that the player can choose for the UI. A language stays marked as beta until a
 * native speaker has reviewed its translation.
 */
@AllArgsConstructor
@Getter
public enum Language {
  /** Its texts are in the resource files without a language suffix, so it has the root locale. */
  ENGLISH("English", Locale.ROOT, Locale.US),
  GERMAN("Deutsch (Beta)", Locale.GERMAN, Locale.GERMANY),
  FRENCH("Français (Beta)", Locale.FRENCH, Locale.FRANCE),
  ITALIAN("Italiano (Beta)", Locale.ITALIAN, Locale.ITALY),
  SIMPLIFIED_CHINESE("简体中文 (Beta)", Locale.SIMPLIFIED_CHINESE, Locale.SIMPLIFIED_CHINESE);

  @NonNls private final String displayName;
  private final Locale resourceLocale;

  /** The locale for the texts that Swing itself shows, like the buttons of a file chooser. */
  private final Locale swingLocale;
}
