package games.strategy.engine.lobby.moderator.toolbox.tabs.reports;

import java.util.List;
import lombok.AllArgsConstructor;
import org.triplea.http.client.lobby.moderator.PlayerSummary;
import org.triplea.http.client.lobby.moderator.RecordInfractionRequest;
import org.triplea.http.client.lobby.moderator.toolbox.banned.user.ToolboxUserBanClient;
import org.triplea.http.client.lobby.moderator.toolbox.report.ToolboxReportClient;
import org.triplea.http.client.lobby.report.PlayerReport;
import org.triplea.java.DateTimeFormatterUtil;

@AllArgsConstructor
class ReportsTabModel {
  static final int CHAT_BUTTON_COLUMN = 4;
  static final int INFRACTION_BUTTON_COLUMN = 5;
  static final int CLOSE_BUTTON_COLUMN = 6;

  private final ToolboxReportClient toolboxReportClient;
  private final ToolboxUserBanClient toolboxUserBanClient;

  static List<String> fetchTableHeaders() {
    return List.of("Date", "Player", "Reason", "Reported By", "", "", "");
  }

  List<PlayerReport> fetchReports() {
    return toolboxReportClient.fetchReports();
  }

  static List<String> toTableRow(final PlayerReport report) {
    return List.of(
        DateTimeFormatterUtil.formatEpochMilli(
            report.getEpochMilliDate(), DateTimeFormatterUtil.FormatOption.WITHOUT_TIMEZONE),
        report.getReportedName(),
        report.getReason(),
        report.getReporterName(),
        "Show Chat",
        report.getReportedSystemId() == null ? "" : "Record Infraction",
        "Close");
  }

  void closeReport(final PlayerReport report) {
    toolboxReportClient.closeReport(report.getId());
  }

  PlayerSummary fetchInfractions(final PlayerReport report) {
    return toolboxUserBanClient.fetchInfractions(report.getReportedSystemId());
  }

  void recordInfraction(final RecordInfractionRequest request) {
    toolboxUserBanClient.recordInfraction(request);
  }
}
