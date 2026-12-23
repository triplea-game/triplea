package games.strategy.engine.lobby.moderator.toolbox.tabs.moderators;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.framework.I18n;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.Getter;
import org.triplea.http.client.lobby.moderator.toolbox.management.ToolboxModeratorManagementClient;
import org.triplea.java.DateTimeFormatterUtil;

class ModeratorsTabModel {
  private static final Function<Long, String> dateTimeFormatter =
      epochMillis ->
          DateTimeFormatterUtil.formatEpochMilli(
              epochMillis, DateTimeFormatterUtil.FormatOption.WITHOUT_TIMEZONE);

  private final ToolboxModeratorManagementClient toolboxModeratorManagementClient;

  @Getter private final boolean isAdmin;

  ModeratorsTabModel(final ToolboxModeratorManagementClient toolboxModeratorManagementClient) {
    this.toolboxModeratorManagementClient = toolboxModeratorManagementClient;
    isAdmin = toolboxModeratorManagementClient.isCurrentUserAdmin();
  }

  @VisibleForTesting
  static String removeModButtonText() {
    return I18n.text("lobby.ModeratorsTabModel.removeMod");
  }

  @VisibleForTesting
  static String makeAdminButtonText() {
    return I18n.text("lobby.ModeratorsTabModel.makeAdmin");
  }

  List<String> fetchTableHeaders() {
    final String name = I18n.text("lobby.ModeratorsTabModel.name");
    final String lastLogin = I18n.text("lobby.ModeratorsTabModel.lastLogin");
    return isAdmin() ? List.of(name, lastLogin, "", "") : List.of(name, lastLogin);
  }

  List<List<String>> fetchTableData() {
    return toolboxModeratorManagementClient.fetchModeratorList().stream()
        .map(
            modInfo ->
                isAdmin
                    ? List.of(
                        modInfo.getName(),
                        Optional.ofNullable(modInfo.getLastLoginEpochMillis())
                            .map(dateTimeFormatter)
                            .orElse(""),
                        removeModButtonText(),
                        makeAdminButtonText())
                    : List.of(
                        modInfo.getName(),
                        Optional.ofNullable(modInfo.getLastLoginEpochMillis())
                            .map(dateTimeFormatter)
                            .orElse("")))
        .collect(Collectors.toList());
  }

  void removeMod(final String user) {
    toolboxModeratorManagementClient.removeMod(user);
  }

  void addAdmin(final String user) {
    toolboxModeratorManagementClient.addAdmin(user);
  }

  boolean checkUserExists(final String user) {
    return toolboxModeratorManagementClient.checkUserExists(user);
  }

  void addModerator(final String user) {
    toolboxModeratorManagementClient.addModerator(user);
  }
}
