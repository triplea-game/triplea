package games.strategy.engine.data.properties;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.framework.I18n;
import lombok.experimental.UtilityClass;

/**
 * Display names of the game properties that the engine knows. The names themselves stay English, as
 * maps and saved games use them.
 */
@UtilityClass
class GamePropertyNames {
  /** Returns the name to show for a property. A property that only a map knows keeps its name. */
  static String getDisplayName(final String propertyName) {
    final String key = getKey(propertyName);
    if (I18n.hasText(key)) {
      return I18n.text(key);
    }
    if (propertyName.endsWith(" bid")) {
      return I18n.text("settings.GamePropertyNames.bid", prefix(propertyName, " bid"));
    }
    if (propertyName.endsWith(" Economic Victory")) {
      return I18n.text(
          "settings.GamePropertyNames.economicVictoryForAlliance",
          prefix(propertyName, " Economic Victory"));
    }
    if (propertyName.endsWith(" Honorable Victory VCs")) {
      return I18n.text(
          "settings.GamePropertyNames.honorableVictoryVcs",
          prefix(propertyName, " Honorable Victory VCs"));
    }
    if (propertyName.endsWith(" Total Victory VCs")) {
      return I18n.text(
          "settings.GamePropertyNames.totalVictoryVcs", prefix(propertyName, " Total Victory VCs"));
    }
    return propertyName;
  }

  @VisibleForTesting
  static String getKey(final String propertyName) {
    return "settings.GameProperty." + propertyName.replaceAll("\\W", "");
  }

  private static String prefix(final String propertyName, final String suffix) {
    return propertyName.substring(0, propertyName.length() - suffix.length());
  }
}
