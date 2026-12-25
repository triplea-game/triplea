package games.strategy.triplea.settings;

import java.util.Collection;
import java.util.function.Consumer;

/**
 * A SelectionComponent represents a UI component that a user can use to update the value of a
 * ClientSetting. Instances of this type are created in: {@code SelectionComponentFactory}
 *
 * @param <T> The Type of the underlying UI Component
 */
public interface SelectionComponent<T> {
  T getUiComponent();

  /** The settings that this component shows and edits. */
  Collection<GameSetting<?>> getSettings();

  /**
   * Whether the component needs the full width of the page, rather than a spot next to the title.
   */
  default boolean isWide() {
    return false;
  }

  /**
   * Sets who stores what the player enters. The listener gets each edit as it is finished, on the
   * EDT; the component itself never changes a setting.
   */
  void setEditListener(Consumer<SettingEdit> listener);

  /** Finishes an edit that is still being typed, eg: because the window closes. */
  default void finishEdit() {}

  /** Shows the default value and sends it to the edit listener. */
  void resetToDefault();

  /** Shows the stored value. */
  void reset();
}
