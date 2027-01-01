package org.triplea.http.client.lobby.moderator.toolbox.report;

import feign.RequestLine;
import java.net.URI;
import java.util.List;
import org.triplea.domain.data.ApiKey;
import org.triplea.http.client.HttpClient;
import org.triplea.http.client.ServerPaths;
import org.triplea.http.client.lobby.AuthenticationHeaders;
import org.triplea.http.client.lobby.report.PlayerReport;

/** Lets moderators see and close the reports of players about others. */
public interface ToolboxReportClient {
  static ToolboxReportClient newClient(final URI lobbyUri, final ApiKey apiKey) {
    return HttpClient.newClient(
        ToolboxReportClient.class, lobbyUri, new AuthenticationHeaders(apiKey).createHeaders());
  }

  @RequestLine("GET " + ServerPaths.FETCH_REPORTS_PATH)
  List<PlayerReport> fetchReports();

  /** Refused with status 400 if somebody has closed the report already. */
  @RequestLine("POST " + ServerPaths.CLOSE_REPORT_PATH)
  void closeReport(long reportId);
}
