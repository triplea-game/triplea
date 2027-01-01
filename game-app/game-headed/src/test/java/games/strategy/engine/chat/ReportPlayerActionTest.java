package games.strategy.engine.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.triplea.domain.data.UserName;
import org.triplea.http.client.lobby.report.ReportPlayerRequest;

class ReportPlayerActionTest {
  @Test
  void reportHasTheLastTwentyLinesAndNamesWithoutNumbers() {
    final ChatTransmitter chatTransmitter = mock(ChatTransmitter.class);
    when(chatTransmitter.getLocalUserName()).thenReturn(UserName.of("reporter (1)"));
    final Chat chat = new Chat(chatTransmitter);
    for (int i = 1; i <= 25; i++) {
      chat.messageReceived(UserName.of("troll"), "line " + i);
    }

    final ReportPlayerRequest report =
        ReportPlayerAction.buildReport(chat, "troll (2)", "x".repeat(300));

    assertThat(report.getReporterName()).isEqualTo("reporter");
    assertThat(report.getReportedName()).isEqualTo("troll");
    assertThat(report.getReason()).hasSizeLessThanOrEqualTo(200);
    assertThat(report.getChat()).startsWith("troll: line 6\n").endsWith("\ntroll: line 25");
  }
}
