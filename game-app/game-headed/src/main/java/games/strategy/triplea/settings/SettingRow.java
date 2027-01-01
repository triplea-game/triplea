package games.strategy.triplea.settings;

import com.formdev.flatlaf.util.UIScale;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.lookandfeel.LookAndFeel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.triplea.swing.JButtonBuilder;

/** One setting in the settings window: stores its edits as they are made and says so below it. */
final class SettingRow {
  private static final int TEXT_WIDTH = 330;
  private static final int STATUS_WIDTH = 130;

  /** Characters that fit into {@link #STATUS_WIDTH}. */
  private static final int STATUS_LINE_LENGTH = 22;

  /** As wide as the page leaves room for, next to the Undo button. */
  private static final int WIDE_STATUS_WIDTH = 440;

  /** Characters that fit into {@link #WIDE_STATUS_WIDTH}. */
  private static final int WIDE_STATUS_LINE_LENGTH = 75;

  private static final Color SAVED_ON_LIGHT = new Color(0x1B7F3B);
  private static final Color SAVED_ON_DARK = new Color(0x57C27A);
  private static final Color NOT_SAVED_ON_LIGHT = new Color(0xB3261E);
  private static final Color NOT_SAVED_ON_DARK = new Color(0xFF8A80);

  private final SelectionComponent<JComponent> component;
  private final Runnable flushSettings;
  private final List<Runnable> listenerRemovals;
  private final JLabel statusLabel = SettingsStyle.label("", label -> colorStatus());
  private final JButton undoButton =
      new JButtonBuilder()
          .title(I18n.text("settings.SettingRow.undo"))
          .actionListener(this::undo)
          .build();
  private final JPanel statusPanel =
      new JPanel(new BorderLayout(4, 0)) {
        private static final long serialVersionUID = 1L;

        /** Keeps room for the status, so that the rows below don't jump when it shows up. */
        @Override
        public Dimension getPreferredSize() {
          final Dimension size = super.getPreferredSize();
          return new Dimension(
              size.width, Math.max(size.height, undoButton.getPreferredSize().height));
        }
      };
  private RowStatus status = RowStatus.NONE;
  private boolean storing;

  SettingRow(final SelectionComponent<JComponent> component, final Runnable flushSettings) {
    this.component = component;
    this.flushSettings = flushSettings;
    // only some look-and-feels know this; the others show a normal button
    undoButton.putClientProperty("JButton.buttonType", "toolBarButton");
    undoButton.setMargin(new Insets(0, 4, 0, 4));
    statusPanel.add(statusLabel, BorderLayout.CENTER);
    statusPanel.add(undoButton, BorderLayout.EAST);
    show(RowStatus.NONE);
    component.setEditListener(this::apply);
    listenerRemovals =
        component.getSettings().stream()
            .map(setting -> listen(setting, this::settingChanged))
            .toList();
  }

  private static <T> Runnable listen(final GameSetting<T> setting, final Runnable action) {
    final Consumer<GameSetting<T>> listener = changed -> action.run();
    setting.addListener(listener);
    return () -> setting.removeListener(listener);
  }

  JComponent getControl() {
    return component.getUiComponent();
  }

  RowStatus getStatus() {
    return status;
  }

  /** The whole row: title, description, control and status. */
  JComponent newPanel(final String title, final String description) {
    final JPanel panel = new JPanel(new GridBagLayout());
    panel.setBorder(BorderFactory.createEmptyBorder(10, 0, 10, 0));
    final JLabel titleLabel =
        SettingsStyle.label(title, label -> label.setFont(SettingsStyle.font(Font.BOLD, 1.05f)));
    final JComponent control = component.getUiComponent();
    titleLabel.setLabelFor(control);
    control.getAccessibleContext().setAccessibleName(title);
    control.getAccessibleContext().setAccessibleDescription(description);
    final boolean wide = component.isWide();

    panel.add(titleLabel, constraints(0, 0, 1, 1, GridBagConstraints.WEST, new Insets(0, 0, 0, 0)));
    if (!description.isBlank()) {
      panel.add(
          newDescription(description),
          constraints(0, 1, 1, 1, GridBagConstraints.NORTHWEST, new Insets(3, 0, 0, 0)));
    }
    if (wide) {
      panel.add(control, constraints(0, 2, 2, 1, GridBagConstraints.WEST, new Insets(8, 0, 0, 0)));
      panel.add(
          statusPanel, constraints(0, 3, 2, 1, GridBagConstraints.WEST, new Insets(6, 0, 0, 0)));
    } else {
      final JPanel right = new JPanel(new GridBagLayout());
      right.add(control, constraints(0, 0, 1, 1, GridBagConstraints.EAST, new Insets(0, 0, 0, 0)));
      right.add(
          statusPanel, constraints(0, 1, 1, 1, GridBagConstraints.EAST, new Insets(2, 0, 0, 0)));
      panel.add(
          right, constraints(1, 0, 1, 2, GridBagConstraints.NORTHEAST, new Insets(0, 15, 0, 0)));
    }
    return panel;
  }

  private static JLabel newDescription(final String description) {
    return SettingsStyle.label(
        "<html><div style='width:"
            + UIScale.scale(TEXT_WIDTH)
            + "px'>"
            + escapeHtml(description).replace("\n", "<br>")
            + "</div></html>",
        label -> label.setForeground(SettingsStyle.mutedForeground()));
  }

  private static GridBagConstraints constraints(
      final int x,
      final int y,
      final int width,
      final int height,
      final int anchor,
      final Insets insets) {
    return new GridBagConstraints(
        x, y, width, height, x == 0 ? 1 : 0, 0, anchor, GridBagConstraints.NONE, insets, 0, 0);
  }

  private void apply(final SettingEdit edit) {
    final RowStatus next = edit.statusAfter(status);
    if (edit.hasChanges()) {
      store(edit::store);
    }
    show(next);
  }

  private void store(final Runnable action) {
    storing = true;
    try {
      action.run();
    } finally {
      storing = false;
    }
    flushSettings.run();
  }

  /** Follows a change from elsewhere, eg: the View menu or 'Don't show this warning again'. */
  private void settingChanged() {
    if (!SwingUtilities.isEventDispatchThread()) {
      SwingUtilities.invokeLater(this::settingChanged);
      return;
    }
    if (!storing) {
      component.reset();
      show(RowStatus.NONE);
    }
  }

  void undo() {
    final List<EnteredValue<?>> undoable = status.undoable();
    store(() -> undoable.forEach(EnteredValue::restoreOriginal));
    component.reset();
    // last, because resetting the controls can report edits
    show(RowStatus.NONE);
  }

  void finishEdit() {
    component.finishEdit();
  }

  void resetToDefault() {
    component.resetToDefault();
  }

  void dispose() {
    listenerRemovals.forEach(Runnable::run);
  }

  private void show(final RowStatus newStatus) {
    status = newStatus;
    colorStatus();
    statusLabel.setText(toHtml(newStatus.text()));
    undoButton.setVisible(!newStatus.undoable().isEmpty());
  }

  private String toHtml(final String text) {
    final boolean wide = component.isWide();
    final boolean wraps = text.length() > (wide ? WIDE_STATUS_LINE_LENGTH : STATUS_LINE_LENGTH);
    final String style =
        String.format(
            " style='text-align:%s;width:%dpx'",
            wide ? "left" : "right", UIScale.scale(wide ? WIDE_STATUS_WIDTH : STATUS_WIDTH));
    return "<html><div"
        + (wraps ? style : "")
        + ">"
        + escapeHtml(text).replace("\n", "<br>")
        + "</div></html>";
  }

  private void colorStatus() {
    // the label asks for its style before this row is complete
    if (statusLabel == null) {
      return;
    }
    final boolean dark = LookAndFeel.isCurrentLookAndFeelDark();
    if (status instanceof RowStatus.NotSaved) {
      statusLabel.setForeground(dark ? NOT_SAVED_ON_DARK : NOT_SAVED_ON_LIGHT);
    } else {
      statusLabel.setForeground(dark ? SAVED_ON_DARK : SAVED_ON_LIGHT);
    }
  }

  private static String escapeHtml(final String text) {
    return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }
}
