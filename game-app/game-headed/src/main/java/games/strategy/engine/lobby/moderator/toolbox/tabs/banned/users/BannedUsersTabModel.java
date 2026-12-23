package games.strategy.engine.lobby.moderator.toolbox.tabs.banned.users;

import games.strategy.engine.framework.I18n;
import java.util.List;
import java.util.stream.Collectors;
import lombok.AllArgsConstructor;
import org.triplea.http.client.lobby.moderator.toolbox.banned.user.ToolboxUserBanClient;
import org.triplea.java.DateTimeFormatterUtil;

@AllArgsConstructor
class BannedUsersTabModel {

  private final ToolboxUserBanClient toolboxUserBanClient;

  static String removeButtonText() {
    return I18n.text("lobby.BannedUsersTabModel.remove");
  }

  static List<String> fetchTableHeaders() {
    return List.of(
        I18n.text("lobby.BannedUsersTabModel.banId"),
        I18n.text("lobby.BannedUsersTabModel.username"),
        I18n.text("lobby.BannedUsersTabModel.dateBanned"),
        "IP",
        I18n.text("lobby.BannedUsersTabModel.hashedMac"),
        I18n.text("lobby.BannedUsersTabModel.banExpiry"),
        "");
  }

  List<List<String>> fetchTableData() {
    return toolboxUserBanClient.getUserBans().stream()
        .map(
            userBan ->
                List.of(
                    userBan.getBanId(),
                    userBan.getUsername(),
                    DateTimeFormatterUtil.formatEpochMilli(
                        userBan.getBanDate(), DateTimeFormatterUtil.FormatOption.WITHOUT_TIMEZONE),
                    userBan.getIp(),
                    userBan.getHashedMac(),
                    DateTimeFormatterUtil.formatEpochMilli(
                        userBan.getBanExpiry(),
                        DateTimeFormatterUtil.FormatOption.WITHOUT_TIMEZONE),
                    removeButtonText()))
        .collect(Collectors.toList());
  }

  void removeBan(final String banId) {
    toolboxUserBanClient.removeUserBan(banId);
  }
}
