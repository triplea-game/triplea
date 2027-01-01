package games.strategy.triplea.settings;

import java.util.Objects;
import java.util.Optional;

/** The value a control in the settings window holds for one setting. */
public record EnteredValue<T>(TrackedSetting<T> tracked, Optional<T> value) {

  boolean isStored() {
    return isSame(tracked.setting().getValue());
  }

  boolean isOriginal() {
    return isSame(tracked.original());
  }

  // credentials are char arrays, which Optional.equals compares by identity
  private boolean isSame(final Optional<T> other) {
    return Objects.deepEquals(value.orElse(null), other.orElse(null));
  }

  /** Why this value can't be stored. The stored value and the default are always fine. */
  Optional<String> problem() {
    return isStored() || isSame(tracked.setting().getDefaultValue())
        ? Optional.empty()
        : value.flatMap(tracked.setting()::validateValue);
  }

  void store() {
    tracked.setting().setValue(value.orElse(null));
  }

  void restoreOriginal() {
    tracked.setting().setValue(tracked.original().orElse(null));
  }
}
