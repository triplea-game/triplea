package games.strategy.engine.lobby.moderator.toolbox.tabs.reports;

import com.google.common.annotations.VisibleForTesting;
import feign.FeignException;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.lobby.client.ui.action.RecordInfractionAction;
import java.awt.Component;
import java.util.List;
import java.util.function.Supplier;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.JTable;
import lombok.extern.slf4j.Slf4j;
import org.triplea.http.client.lobby.moderator.toolbox.banned.user.ToolboxUserBanClient;
import org.triplea.http.client.lobby.moderator.toolbox.report.ToolboxReportClient;
import org.triplea.http.client.lobby.report.PlayerReport;
import org.triplea.swing.ButtonColumn;
import org.triplea.swing.JButtonBuilder;
import org.triplea.swing.JTableBuilder;
import org.triplea.swing.JTextAreaBuilder;
import org.triplea.swing.SwingComponents;
import org.triplea.swing.jpanel.JPanelBuilder;

/**
 * Shows the reports of players that nobody has dealt with, with buttons to read the chat, to record
 * an infraction, and to close the report.
 */
@Slf4j
public final class ReportsTab implements Supplier<Component> {
  private static final int[] COLUMN_WIDTHS = {120, 100, 400, 100, 110, 150, 90};

  private final JFrame parentFrame;
  private final ReportsTabModel model;
  private final JTable table =
      JTableBuilder.builder().columnNames(ReportsTabModel.fetchTableHeaders()).build();

  /** In the order of the rows of the table model. */
  private List<PlayerReport> reports = List.of();

  public ReportsTab(
      final JFrame parentFrame,
      final ToolboxReportClient toolboxReportClient,
      final ToolboxUserBanClient toolboxUserBanClient) {
    this.parentFrame = parentFrame;
    model = new ReportsTabModel(toolboxReportClient, toolboxUserBanClient);
  }

  @Override
  public Component get() {
    for (int i = 0; i < COLUMN_WIDTHS.length; i++) {
      table.getColumnModel().getColumn(i).setPreferredWidth(COLUMN_WIDTHS[i]);
    }
    ButtonColumn.attachButtonColumn(
        table, ReportsTabModel.CHAT_BUTTON_COLUMN, (row, m) -> showChat(reports.get(row)));
    ButtonColumn.attachButtonColumn(
        table,
        ReportsTabModel.INFRACTION_BUTTON_COLUMN,
        (row, m) -> recordInfraction(reports.get(row)));
    ButtonColumn.attachButtonColumn(
        table, ReportsTabModel.CLOSE_BUTTON_COLUMN, (row, m) -> closeReport(reports.get(row)));
    refresh();

    return new JPanelBuilder()
        .border(10)
        .borderLayout()
        .addNorth(
            new JButtonBuilder()
                .title(I18n.text("common.refresh"))
                .actionListener(this::refresh)
                .build())
        .addCenter(SwingComponents.newJScrollPane(table))
        .build();
  }

  private void refresh() {
    reports = model.fetchReports();
    JTableBuilder.setData(table, reports.stream().map(ReportsTabModel::toTableRow).toList());
  }

  private void showChat(final PlayerReport report) {
    JOptionPane.showMessageDialog(
        parentFrame,
        buildChat(report),
        I18n.text("lobby.ReportsTab.chat.title", report.getReportedName()),
        JOptionPane.PLAIN_MESSAGE);
  }

  @VisibleForTesting
  static Component buildChat(final PlayerReport report) {
    return SwingComponents.newJScrollPane(
        new JTextAreaBuilder()
            .readOnly()
            .rows(20)
            .columns(60)
            .text(
                String.join(
                    "\n\n",
                    I18n.text("lobby.ReportsTabModel.reason") + ": " + report.getReason(),
                    I18n.text("lobby.ReportsTab.chat.source", report.getReporterName()),
                    report.getChat()))
            .build());
  }

  private void recordInfraction(final PlayerReport report) {
    if (report.getReportedSystemId() == null) {
      return;
    }
    RecordInfractionAction.builder()
        .parent(parentFrame)
        .playerName(report.getReportedName())
        .playerLookup(() -> model.fetchInfractions(report))
        .playerIdentifier(
            request ->
                request
                    .username(report.getReportedName())
                    .systemId(report.getReportedSystemId())
                    .ip(report.getReportedIp()))
        .requestSender(model::recordInfraction)
        .build()
        .showDialog();
  }

  private void closeReport(final PlayerReport report) {
    try {
      model.closeReport(report);
    } catch (final FeignException.BadRequest e) {
      log.info("Somebody else has closed the report about {}", report.getReportedName(), e);
    }
    refresh();
  }
}
