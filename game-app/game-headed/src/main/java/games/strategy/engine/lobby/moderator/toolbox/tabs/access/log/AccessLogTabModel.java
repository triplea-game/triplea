package games.strategy.engine.lobby.moderator.toolbox.tabs.access.log;

import games.strategy.engine.framework.I18n;
import java.util.List;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.triplea.http.client.lobby.moderator.PlayerSummary;
import org.triplea.http.client.lobby.moderator.RecordInfractionRequest;
import org.triplea.http.client.lobby.moderator.toolbox.PagingParams;
import org.triplea.http.client.lobby.moderator.toolbox.banned.name.ToolboxUsernameBanClient;
import org.triplea.http.client.lobby.moderator.toolbox.banned.user.ToolboxUserBanClient;
import org.triplea.http.client.lobby.moderator.toolbox.log.AccessLogData;
import org.triplea.http.client.lobby.moderator.toolbox.log.AccessLogSearchRequest;
import org.triplea.http.client.lobby.moderator.toolbox.log.ToolboxAccessLogClient;
import org.triplea.java.DateTimeFormatterUtil;

@RequiredArgsConstructor
class AccessLogTabModel {
  private final ToolboxAccessLogClient toolboxAccessLogClient;
  private final ToolboxUserBanClient toolboxUserBanClient;
  private final ToolboxUsernameBanClient toolboxUsernameBanClient;

  static List<String> fetchTableHeaders() {
    return List.of(
        I18n.text("lobby.AccessLogTabModel.accessDate"),
        I18n.text("common.username"),
        "IP",
        I18n.text("lobby.AccessLogTabModel.systemId"),
        I18n.text("lobby.AccessLogTabModel.registered"),
        "",
        "");
  }

  List<List<String>> fetchTableData(final PagingParams pagingParams) {
    return toolboxAccessLogClient.getAccessLog(pagingParams).stream()
        .map(AccessLogTabModel::mapAccessLogDataToTable)
        .collect(Collectors.toList());
  }

  private static List<String> mapAccessLogDataToTable(final AccessLogData accessLogData) {
    return List.of(
        DateTimeFormatterUtil.formatEpochMilli(
            accessLogData.getAccessDate(), DateTimeFormatterUtil.FormatOption.WITHOUT_TIMEZONE),
        accessLogData.getUsername(),
        accessLogData.getIp(),
        accessLogData.getSystemId(),
        accessLogData.isRegistered() ? I18n.text("lobby.AccessLogTabModel.yes") : "",
        I18n.text("lobby.AccessLogTabModel.banName"),
        I18n.text("lobby.RecordInfractionAction.name"));
  }

  List<List<String>> fetchSearchData(
      final AccessLogSearchRequest accessLogSearchParams, final PagingParams pagingParams) {
    return toolboxAccessLogClient.getAccessLog(accessLogSearchParams, pagingParams).stream()
        .map(AccessLogTabModel::mapAccessLogDataToTable)
        .collect(Collectors.toList());
  }

  void banUserName(final String username) {
    toolboxUsernameBanClient.addUsernameBan(username);
  }

  PlayerSummary fetchInfractions(final String systemId) {
    return toolboxUserBanClient.fetchInfractions(systemId);
  }

  void recordInfraction(final RecordInfractionRequest request) {
    toolboxUserBanClient.recordInfraction(request);
  }
}
