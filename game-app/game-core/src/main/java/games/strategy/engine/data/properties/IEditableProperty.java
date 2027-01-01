package games.strategy.engine.data.properties;

import java.io.Serializable;
import javax.annotation.Nullable;

/**
 * An editable property.
 *
 * @param <T> The generic Type of the value being stored.
 */
public interface IEditableProperty<T> extends Serializable {
  /**
   * get the name of the property.
   *
   * @return the name
   */
  String getName();

  /**
   * Get the value of the property.
   *
   * @return the value
   */
  T getValue();

  /** Indicates the object is a valid object for setting as our value. */
  boolean validate(Object value);

  /**
   * Set the value of the property (programmatically), GUI would normally use the editor.
   *
   * @param value the new value
   */
  void setValue(T value);

  /** Description of what this property is, can be used for tooltip. */
  String getDescription();

  /** A short text to always show with the property, or null for none. */
  default @Nullable String getNote() {
    return null;
  }

  /** If {@link #getNote} advises against something, so that it can stand out. */
  default boolean isNoteWarning() {
    return false;
  }

  int getRowsNeeded();

  @SuppressWarnings("unchecked")
  default boolean setValueIfValid(final Object object) {
    if (validate(object)) {
      setValue((T) object);
      return true;
    }
    return false;
  }

  default void validateAndSet(final Object object) {
    if (!setValueIfValid(object)) {
      throw new IllegalArgumentException(
          "Invalid value " + object + " for class " + getClass().getCanonicalName());
    }
  }
}
