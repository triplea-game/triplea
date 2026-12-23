package games.strategy.engine.lobby.moderator.toolbox.tabs.banned.names;

import games.strategy.engine.framework.I18n;
import java.util.List;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import lombok.Builder;
import org.triplea.http.client.lobby.moderator.toolbox.banned.name.ToolboxUsernameBanClient;
import org.triplea.java.DateTimeFormatterUtil;

/** Model object interacts with backend, does not hold state and is not aware of UI components. */
@Builder
class BannedUsernamesTabModel {

  @Nonnull private final ToolboxUsernameBanClient toolboxUsernameBanClient;

  static String removeButtonText() {
    return I18n.text("lobby.BannedUsernamesTabModel.remove");
  }

  static List<String> fetchTableHeaders() {
    return List.of(
        I18n.text("lobby.BannedUsernamesTabModel.username"),
        I18n.text("lobby.BannedUsernamesTabModel.dateBanned"),
        "");
  }

  List<List<String>> fetchTableData() {
    return toolboxUsernameBanClient.getUsernameBans().stream()
        .map(
            banData ->
                List.of(
                    banData.getBannedName(),
                    DateTimeFormatterUtil.formatEpochMilli(
                        banData.getBanDate(), DateTimeFormatterUtil.FormatOption.WITHOUT_TIMEZONE),
                    removeButtonText()))
        .collect(Collectors.toList());
  }

  void removeUsernameBan(final String usernameBanToRemove) {
    toolboxUsernameBanClient.removeUsernameBan(usernameBanToRemove);
  }

  void addUsernameBan(final String usernameToBan) {
    toolboxUsernameBanClient.addUsernameBan(usernameToBan);
  }
}
