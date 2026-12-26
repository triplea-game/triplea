package games.strategy.engine.lobby.moderator.toolbox.tabs.banned.users;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Strings;
import java.util.List;
import java.util.stream.Collectors;
import lombok.AllArgsConstructor;
import org.triplea.http.client.lobby.moderator.toolbox.banned.user.ToolboxUserBanClient;
import org.triplea.java.DateTimeFormatterUtil;

@AllArgsConstructor
class BannedUsersTabModel {
  static final int REMOVE_BUTTON_COLUMN = 9;
  @VisibleForTesting static final String REMOVE_BUTTON_TEXT = "Remove";

  private final ToolboxUserBanClient toolboxUserBanClient;

  static List<String> fetchTableHeaders() {
    return List.of(
        "Ban ID",
        "Username",
        "Date Banned",
        "IP",
        "Hashed Mac",
        "Ban Expiry",
        "Level",
        "Reason",
        "Moderator",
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
                    REMOVE_BUTTON_TEXT))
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
