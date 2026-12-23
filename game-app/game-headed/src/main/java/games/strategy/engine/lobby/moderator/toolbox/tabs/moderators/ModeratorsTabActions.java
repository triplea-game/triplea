package games.strategy.engine.lobby.moderator.toolbox.tabs.moderators;

import games.strategy.engine.framework.I18n;
import games.strategy.engine.lobby.moderator.toolbox.MessagePopup;
import java.awt.Component;
import java.util.function.BiConsumer;
import javax.annotation.Nonnull;
import javax.swing.JFrame;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.table.DefaultTableModel;
import lombok.Builder;
import org.triplea.swing.JTableBuilder;
import org.triplea.swing.SwingComponents;

/** Tab with a table showing list of moderators. */
@Builder
final class ModeratorsTabActions {
  private static final String GENERATE_KEY_LABEL =
      "<html>Copy/Paste the key below and provide it to the moderator. "
          + "This is the only time the key will be shown.";

  @Nonnull private final JFrame parentFrame;
  @Nonnull private final ModeratorsTabModel moderatorsTabModel;

  BiConsumer<Integer, DefaultTableModel> removeModAction(final JFrame parentFrame) {
    return (rowNum, tableModel) -> {
      final String user = extractUserName(rowNum, tableModel);

      SwingComponents.promptUser(
          I18n.text("lobby.ModeratorsTabActions.remove.title"),
          I18n.text("lobby.ModeratorsTabActions.remove.message", user),
          () -> {
            moderatorsTabModel.removeMod(user);
            MessagePopup.showMessage(
                parentFrame, I18n.text("lobby.ModeratorsTabActions.removed", user));

            tableModel.removeRow(rowNum);
          });
    };
  }

  private static String extractUserName(final int rowNum, final DefaultTableModel tableModel) {
    return (String) tableModel.getValueAt(rowNum, 0);
  }

  BiConsumer<Integer, DefaultTableModel> addAdminAction(final JFrame parentFrame) {
    return (rowNum, tableModel) -> {
      final String user = extractUserName(rowNum, tableModel);

      SwingComponents.promptUser(
          I18n.text("lobby.ModeratorsTabActions.addAdmin.title"),
          I18n.text("lobby.ModeratorsTabActions.addAdmin.message", user),
          () -> {
            moderatorsTabModel.addAdmin(user);
            MessagePopup.showMessage(
                parentFrame, I18n.text("lobby.ModeratorsTabActions.adminAdded", user));
          });
    };
  }

  void addModerator(final JTextField addField, final Component button) {
    moderatorsTabModel.addModerator(addField.getText().trim());
    addField.setText("");
    button.setEnabled(false);
  }

  void refreshTableData(final JTable table) {
    JTableBuilder.setData(table, moderatorsTabModel.fetchTableData());
  }
}
