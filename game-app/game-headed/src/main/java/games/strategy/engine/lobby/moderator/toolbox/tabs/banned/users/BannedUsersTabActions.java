package games.strategy.engine.lobby.moderator.toolbox.tabs.banned.users;

import games.strategy.engine.framework.I18n;
import games.strategy.engine.lobby.moderator.toolbox.MessagePopup;
import java.util.function.BiConsumer;
import javax.swing.JFrame;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;
import lombok.Builder;
import org.triplea.swing.JTableBuilder;
import org.triplea.swing.SwingComponents;

@Builder
class BannedUsersTabActions {
  private final JFrame parentFrame;
  private final BannedUsersTabModel bannedUsersTabModel;

  BiConsumer<Integer, DefaultTableModel> removeButtonListener() {
    return (rowNum, tableModel) -> {
      final String bannedUserName = String.valueOf(tableModel.getValueAt(rowNum, 1));

      SwingComponents.promptUser(
          I18n.text("lobby.BannedUsersTabActions.unban.title", bannedUserName),
          I18n.text("lobby.BannedUsersTabActions.unban.message", bannedUserName),
          () -> {
            final String banId = String.valueOf(tableModel.getValueAt(rowNum, 0));
            bannedUsersTabModel.removeBan(banId);

            tableModel.removeRow(rowNum);
            MessagePopup.showMessage(
                parentFrame, I18n.text("lobby.BannedUsersTabActions.unbanned", bannedUserName));
          });
    };
  }

  void refreshTableData(final JTable table) {
    JTableBuilder.setData(table, bannedUsersTabModel.fetchTableData());
  }
}
