package games.strategy.engine.lobby.moderator.toolbox.tabs.reports;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Component;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import org.junit.jupiter.api.Test;
import org.triplea.http.client.lobby.report.PlayerReport;

class ReportsTabTest {
  @Test
  void longChatCanBeScrolled() {
    final Component chat =
        ReportsTab.buildChat(
            PlayerReport.builder()
                .reporterName("reporter")
                .reportedName("troll")
                .reason("insults")
                .chat(("troll: " + "many words ".repeat(18) + "\n").repeat(20))
                .build());
    chat.setSize(chat.getPreferredSize());
    chat.doLayout();

    assertThat(chat)
        .isInstanceOfSatisfying(
            JScrollPane.class,
            scrollPane -> {
              assertThat(scrollPane.getVerticalScrollBar().isVisible()).isTrue();
              assertThat(((JTextArea) scrollPane.getViewport().getView()).getText())
                  .startsWith("Reason: insults");
            });
  }
}
