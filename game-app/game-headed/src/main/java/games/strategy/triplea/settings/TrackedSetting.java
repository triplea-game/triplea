package games.strategy.triplea.settings;

import games.strategy.engine.framework.I18n;
import java.util.Optional;
import java.util.function.Function;
import javax.annotation.Nullable;

/**
 * A setting next to the value it had when the settings window opened, which is what 'was' and
 * 'Undo' refer to.
 *
 * @param originalText The original value as the window shows it; empty if it must stay hidden.
 */
public record TrackedSetting<T>(
    GameSetting<T> setting, Optional<T> original, Optional<String> originalText) {

  public static <T> TrackedSetting<T> of(
      final GameSetting<T> setting, final Function<T, String> display) {
    final Optional<T> original = setting.getValue();
    return new TrackedSetting<>(
        setting, original, Optional.of(original.map(display).orElseGet(TrackedSetting::notSet)));
  }

  static String notSet() {
    return I18n.text("settings.TrackedSetting.notSet");
  }

  /** A setting whose value never shows in the row's status, eg: a password. */
  public static <T> TrackedSetting<T> hidden(final GameSetting<T> setting) {
    return new TrackedSetting<>(setting, setting.getValue(), Optional.empty());
  }

  /** The value a control holds for this setting; {@code null} clears the setting. */
  public EnteredValue<T> enter(final @Nullable T value) {
    return new EnteredValue<>(this, Optional.ofNullable(value));
  }
}
