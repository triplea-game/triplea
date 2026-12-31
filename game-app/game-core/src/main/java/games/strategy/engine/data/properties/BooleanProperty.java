package games.strategy.engine.data.properties;

import javax.annotation.Nullable;

/** Implementation of {@link IEditableProperty} for a Boolean value. */
public class BooleanProperty extends AbstractEditableProperty<Boolean> {
  private static final long serialVersionUID = -7265501762343216435L;

  private boolean value;
  // Saves and clients from before the note leave it out.
  private final @Nullable String note;
  private final boolean noteWarning;

  public BooleanProperty(final String name, final String description, final boolean defaultValue) {
    this(name, description, defaultValue, null, false);
  }

  public BooleanProperty(
      final String name,
      final String description,
      final boolean defaultValue,
      final @Nullable String note,
      final boolean noteWarning) {
    super(name, description);
    value = defaultValue;
    this.note = note;
    this.noteWarning = noteWarning;
  }

  @Override
  public @Nullable String getNote() {
    return note;
  }

  @Override
  public boolean isNoteWarning() {
    return noteWarning;
  }

  @Override
  public Boolean getValue() {
    return value;
  }

  @Override
  public void setValue(final Boolean value) {
    this.value = value;
  }

  public void setValue(final boolean value) {
    this.value = value;
  }

  @Override
  public boolean validate(final Object value) {
    return value instanceof Boolean;
  }
}
