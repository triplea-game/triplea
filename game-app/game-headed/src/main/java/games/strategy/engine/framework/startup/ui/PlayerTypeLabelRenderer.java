package games.strategy.engine.framework.startup.ui;

import java.awt.Component;
import javax.annotation.Nullable;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JList;

/** Shows the label of a player type in the language of the UI. */
class PlayerTypeLabelRenderer extends DefaultListCellRenderer {
  private static final long serialVersionUID = 1L;

  @Override
  public Component getListCellRendererComponent(
      final JList<?> list,
      final @Nullable Object value,
      final int index,
      final boolean isSelected,
      final boolean cellHasFocus) {
    final Object displayValue =
        value instanceof String label ? PlayerTypes.getDisplayName(label) : value;
    return super.getListCellRendererComponent(list, displayValue, index, isSelected, cellHasFocus);
  }
}
