package games.strategy.engine.lobby.moderator.toolbox.tabs.banned.users;

import com.google.common.base.Strings;
import games.strategy.engine.framework.I18n;
import java.util.List;
import java.util.stream.Collectors;
import lombok.AllArgsConstructor;
import org.triplea.http.client.lobby.moderator.toolbox.banned.user.ToolboxUserBanClient;
import org.triplea.java.DateTimeFormatterUtil;

@AllArgsConstructor
class BannedUsersTabModel {
  static final int REMOVE_BUTTON_COLUMN = 9;

  private final ToolboxUserBanClient toolboxUserBanClient;

  static String removeButtonText() {
    return I18n.text("lobby.BannedUsersTabModel.remove");
  }

  static List<String> fetchTableHeaders() {
    return List.of(
        I18n.text("lobby.BannedUsersTabModel.banId"),
        I18n.text("common.username"),
        I18n.text("lobby.BannedUsersTabModel.dateBanned"),
        "IP",
        I18n.text("lobby.BannedUsersTabModel.hashedMac"),
        I18n.text("lobby.BannedUsersTabModel.banExpiry"),
        I18n.text("lobby.BannedUsersTabModel.level"),
        I18n.text("lobby.BannedUsersTabModel.reason"),
        I18n.text("lobby.BannedUsersTabModel.moderator"),
        "");
  }

  List<List<String>> fetchTableData() {
    return toolboxUserBanClient.getUserBans().stream()
        .map(
            userBan ->
                List.of(
                    userBan.getBanId(),
                    userBan.getUsername(),
                    formatDate(userBan.getBanDate()),
                    userBan.getIp(),
                    userBan.getHashedMac(),
                    formatDate(userBan.getBanExpiry()),
                    Strings.nullToEmpty(userBan.getLevel()),
                    Strings.nullToEmpty(userBan.getReason()),
                    Strings.nullToEmpty(userBan.getModeratorName()),
                    removeButtonText()))
        .collect(Collectors.toList());
  }

  private static String formatDate(final long epochMilli) {
    return DateTimeFormatterUtil.formatEpochMilli(
        epochMilli, DateTimeFormatterUtil.FormatOption.WITHOUT_TIMEZONE);
  }

  void removeBan(final String banId) {
    toolboxUserBanClient.removeUserBan(banId);
  }
}
