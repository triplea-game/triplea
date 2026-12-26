package games.strategy.engine.lobby.moderator.toolbox.tabs.banned.users;

import feign.FeignException;
import games.strategy.engine.lobby.moderator.toolbox.MessagePopup;
import java.util.function.BiConsumer;
import javax.swing.JFrame;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;
import lombok.Builder;
import lombok.extern.slf4j.Slf4j;
import org.triplea.swing.JTableBuilder;
import org.triplea.swing.SwingComponents;

@Builder
@Slf4j
class BannedUsersTabActions {
  private final JFrame parentFrame;
  private final BannedUsersTabModel bannedUsersTabModel;

  BiConsumer<Integer, DefaultTableModel> removeButtonListener() {
    return (rowNum, tableModel) -> {
      final String bannedUserName = String.valueOf(tableModel.getValueAt(rowNum, 1));

      SwingComponents.promptUser(
          "Unban " + bannedUserName,
          "Are you sure you want to unban " + bannedUserName + "?",
          () -> {
            final String banId = String.valueOf(tableModel.getValueAt(rowNum, 0));
            bannedUsersTabModel.removeBan(banId);

            tableModel.removeRow(rowNum);
            MessagePopup.showMessage(parentFrame, "Unbanned: " + bannedUserName);
          });
    };
  }

  BiConsumer<Integer, DefaultTableModel> confirmButtonListener(final JTable table) {
    return (rowNum, tableModel) -> {
      final boolean needsConfirmation =
          !String.valueOf(tableModel.getValueAt(rowNum, BannedUsersTabModel.CONFIRM_BUTTON_COLUMN))
              .isEmpty();
      if (!needsConfirmation) {
        return;
      }
      final String bannedUserName = String.valueOf(tableModel.getValueAt(rowNum, 1));
      SwingComponents.promptUser(
          "Confirm Ban",
          "Give " + bannedUserName + " the full length of this ban?",
          () -> {
            try {
              bannedUsersTabModel.confirmBan(String.valueOf(tableModel.getValueAt(rowNum, 0)));
              MessagePopup.showMessage(parentFrame, "Ban confirmed: " + bannedUserName);
            } catch (final FeignException.BadRequest e) {
              log.info("Could not confirm the ban of {}", bannedUserName, e);
              SwingComponents.showDialog(
                  parentFrame,
                  "Ban Not Confirmed",
                  "Either you recorded this infraction yourself, or the ban is over or already"
                      + " confirmed.");
            }
            refreshTableData(table);
          });
    };
  }

  void refreshTableData(final JTable table) {
    JTableBuilder.setData(table, bannedUsersTabModel.fetchTableData());
  }
}
