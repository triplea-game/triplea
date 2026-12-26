package games.strategy.engine.lobby.moderator.toolbox.tabs.banned.users;

import java.awt.Component;
import java.util.function.Supplier;
import javax.swing.JFrame;
import javax.swing.JTable;
import org.triplea.http.client.lobby.moderator.toolbox.banned.user.ToolboxUserBanClient;
import org.triplea.swing.ButtonColumn;
import org.triplea.swing.JButtonBuilder;
import org.triplea.swing.JTableBuilder;
import org.triplea.swing.SwingComponents;
import org.triplea.swing.jpanel.JPanelBuilder;

/**
 * Shows current bans and the infractions of the last 12 months, each with a button to remove it. A
 * ban that waits for a second moderator also has a button to confirm it.
 */
public final class BannedUsersTab implements Supplier<Component> {
  /** Same order as {@link BannedUsersTabModel#fetchTableHeaders()}. */
  private static final int[] COLUMN_WIDTHS = {50, 90, 125, 80, 50, 125, 90, 190, 80, 125, 100, 100};

  private final BannedUsersTabActions bannedUsersTabActions;
  private final BannedUsersTabModel bannedUsersTabModel;

  public BannedUsersTab(final JFrame parentFrame, final ToolboxUserBanClient toolboxUserBanClient) {
    bannedUsersTabModel = new BannedUsersTabModel(toolboxUserBanClient);
    bannedUsersTabActions = new BannedUsersTabActions(parentFrame, bannedUsersTabModel);
  }

  @Override
  public Component get() {
    final JTable table = buildTable();

    return new JPanelBuilder()
        .border(10)
        .borderLayout()
        .addNorth(
            new JButtonBuilder()
                .title("Refresh")
                .actionListener(() -> bannedUsersTabActions.refreshTableData(table))
                .build())
        .addCenter(SwingComponents.newJScrollPane(table))
        .build();
  }

  private JTable buildTable() {
    final JTable table =
        JTableBuilder.builder()
            .columnNames(BannedUsersTabModel.fetchTableHeaders())
            .tableData(bannedUsersTabModel.fetchTableData())
            .build();

    for (int i = 0; i < COLUMN_WIDTHS.length; i++) {
      table.getColumnModel().getColumn(i).setPreferredWidth(COLUMN_WIDTHS[i]);
    }

    ButtonColumn.attachButtonColumn(
        table,
        BannedUsersTabModel.CONFIRM_BUTTON_COLUMN,
        bannedUsersTabActions.confirmButtonListener(table));
    ButtonColumn.attachButtonColumn(
        table,
        BannedUsersTabModel.REMOVE_BUTTON_COLUMN,
        bannedUsersTabActions.removeButtonListener());
    return table;
  }
}
