package games.strategy.triplea.settings;

import java.util.function.Consumer;
import javax.swing.JComponent;

/** Base of the controls in the settings window: passes finished edits on to the listener. */
public abstract class EditableComponent implements SelectionComponent<JComponent> {
  private Consumer<SettingEdit> editListener = edit -> {};

  @Override
  public final void setEditListener(final Consumer<SettingEdit> listener) {
    editListener = listener;
  }

  protected final void publish(final SettingEdit edit) {
    editListener.accept(edit);
  }
}
