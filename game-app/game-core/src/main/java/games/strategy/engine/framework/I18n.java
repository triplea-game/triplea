package games.strategy.engine.framework;

import java.util.Locale;
import java.util.ResourceBundle;
import lombok.Getter;
import lombok.experimental.UtilityClass;
import org.jetbrains.annotations.NonNls;

/**
 * Texts of the UI in the language that the player chose. A text that is not translated yet is shown
 * in English.
 *
 * <p>The texts are in the resource files {@code i18n/<area>.properties}, where the area is the part
 * of the key before the first dot.
 *
 * <p>Do not use this for a text that is saved or sent to other players, like the history: they may
 * use another language.
 */
@UtilityClass
public class I18n {
  /** Without this, a text missing in English files would come from the language of the system. */
  private static final ResourceBundle.Control NO_FALLBACK =
      ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);

  @Getter private static volatile Language language = Language.ENGLISH;

  /**
   * Sets the language of the UI, including the texts of Swing itself. Call it before any UI is
   * created, because existing components keep their texts.
   */
  public static void setLanguage(final Language newLanguage) {
    language = newLanguage;
    Locale.setDefault(newLanguage.getSwingLocale());
    // Numbers stay in the English format, as some are written to files or read back.
    Locale.setDefault(Locale.Category.FORMAT, Locale.US);
  }

  /**
   * Returns the text for a key.
   *
   * @param arguments The values for the placeholders in the text, see {@link String#format}. A text
   *     without arguments is returned as it is.
   */
  public static String text(@NonNls final String key, final Object... arguments) {
    final String text = getBundle(key).getString(key);
    return arguments.length == 0 ? text : String.format(text, arguments);
  }

  /** Whether there is a text for a key that is built from a name, at least in English. */
  public static boolean hasText(@NonNls final String key) {
    return getBundle(key).containsKey(key);
  }

  private static ResourceBundle getBundle(final String key) {
    final String area = key.substring(0, key.indexOf('.'));
    return ResourceBundle.getBundle("i18n." + area, language.getResourceLocale(), NO_FALLBACK);
  }
}
