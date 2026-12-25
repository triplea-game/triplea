package games.strategy.triplea.settings;

import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.lookandfeel.LookAndFeel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import org.triplea.swing.JButtonBuilder;

/** One setting in the settings window: stores its edits as they are made and says so below it. */
final class SettingRow {
  private static final Color SAVED_ON_LIGHT = new Color(0x1B7F3B);
  private static final Color SAVED_ON_DARK = new Color(0x57C27A);
  private static final Color NOT_SAVED_ON_LIGHT = new Color(0xB3261E);
  private static final Color NOT_SAVED_ON_DARK = new Color(0xFF8A80);

  private final SelectionComponent<JComponent> component;
  private final Runnable flushSettings;
  private final JLabel statusLabel = new JLabel();
  private final JButton undoButton =
      new JButtonBuilder()
          .title(I18n.text("settings.SettingRow.undo"))
          .actionListener(this::undo)
          .build();
  private final JPanel statusPanel = new JPanel(new BorderLayout());
  private RowStatus status = RowStatus.NONE;

  SettingRow(final SelectionComponent<JComponent> component, final Runnable flushSettings) {
    this.component = component;
    this.flushSettings = flushSettings;
    final JPanel line = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
    line.add(statusLabel);
    line.add(undoButton);
    statusPanel.add(line, BorderLayout.WEST);
    show(RowStatus.NONE);
    component.setEditListener(this::apply);
  }

  JComponent getControl() {
    return component.getUiComponent();
  }

  JComponent getStatusPanel() {
    return statusPanel;
  }

  RowStatus getStatus() {
    return status;
  }

  private void apply(final SettingEdit edit) {
    final RowStatus next = edit.statusAfter(status);
    if (edit.hasChanges()) {
      edit.store();
      flushSettings.run();
    }
    show(next);
  }

  void undo() {
    status.undoable().forEach(EnteredValue::restoreOriginal);
    flushSettings.run();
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

  private void show(final RowStatus newStatus) {
    status = newStatus;
    final boolean dark = LookAndFeel.isCurrentLookAndFeelDark();
    if (newStatus instanceof RowStatus.NotSaved) {
      statusLabel.setForeground(dark ? NOT_SAVED_ON_DARK : NOT_SAVED_ON_LIGHT);
    } else {
      statusLabel.setForeground(dark ? SAVED_ON_DARK : SAVED_ON_LIGHT);
    }
    statusLabel.setText(toHtml(newStatus.text()));
    undoButton.setVisible(!newStatus.undoable().isEmpty());
    statusPanel.setVisible(!newStatus.text().isEmpty());
  }

  private static String toHtml(final String text) {
    final String escaped = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    return "<html>" + escaped.replace("\n", "<br>") + "</html>";
  }
}
