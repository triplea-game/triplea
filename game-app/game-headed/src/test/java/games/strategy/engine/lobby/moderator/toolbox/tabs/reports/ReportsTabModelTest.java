package games.strategy.engine.lobby.moderator.toolbox.tabs.reports;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.triplea.http.client.lobby.report.PlayerReport;
import org.triplea.java.DateTimeFormatterUtil;

class ReportsTabModelTest {
  @BeforeAll
  static void setDateTimeFormattingToUtc() {
    DateTimeFormatterUtil.setDefaultToUtc();
  }

  private static PlayerReport.PlayerReportBuilder report() {
    return PlayerReport.builder()
        .epochMilliDate(Instant.parse("2026-12-26T10:30:00Z").toEpochMilli())
        .reporterName("reporter")
        .reportedName("troll")
        .reason("slurs")
        .chat("troll: something awful");
  }

  @Test
  void rowMatchesTheHeaders() {
    assertThat(ReportsTabModel.toTableRow(report().reportedSystemId("system-id").build()))
        .containsExactly(
            "2026-12-26 10:30",
            "troll",
            "slurs",
            "reporter",
            "Show Chat",
            "Record Infraction",
            "Close")
        .hasSameSizeAs(ReportsTabModel.fetchTableHeaders());
  }

  @Test
  void noInfractionForAPlayerTheLobbyDoesNotKnow() {
    assertThat(ReportsTabModel.toTableRow(report().build()))
        .element(ReportsTabModel.INFRACTION_BUTTON_COLUMN)
        .isEqualTo("");
  }
}
