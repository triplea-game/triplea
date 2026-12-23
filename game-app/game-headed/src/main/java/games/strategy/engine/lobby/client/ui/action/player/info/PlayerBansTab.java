package games.strategy.engine.lobby.client.ui.action.player.info;

import games.strategy.engine.framework.I18n;
import java.awt.Component;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import lombok.AllArgsConstructor;
import org.triplea.http.client.lobby.moderator.PlayerSummary;
import org.triplea.http.client.lobby.moderator.PlayerSummary.BanInformation;
import org.triplea.java.DateTimeFormatterUtil;
import org.triplea.swing.JTableBuilder;
import org.triplea.swing.SwingComponents;

@AllArgsConstructor
class PlayerBansTab {
  private final PlayerSummary playerSummary;

  String getTabTitle() {
    return I18n.text("lobby.PlayerBansTab.title", playerSummary.getBans().size());
  }

  Component getTabContents() {
    return SwingComponents.newJScrollPane(
        new JTableBuilder<BanInformation>()
            .columnNames(
                I18n.text("lobby.PlayerBansTab.name"),
                I18n.text("lobby.PlayerBansTab.dateBanned"),
                I18n.text("lobby.PlayerBansTab.banExpiry"),
                "IP",
                I18n.text("lobby.PlayerBansTab.systemId"))
            .rowData(
                playerSummary.getBans().stream()
                    .sorted(Comparator.comparing(BanInformation::getEpochMilliStartDate))
                    .collect(Collectors.toList()))
            .rowMapper(
                ban ->
                    List.of(
                        ban.getName(),
                        DateTimeFormatterUtil.formatEpochMilli(ban.getEpochMilliStartDate()),
                        DateTimeFormatterUtil.formatEpochMilli(ban.getEpochMillEndDate()),
                        ban.getIp(),
                        ban.getSystemId()))
            .build());
  }
}
