package games.strategy.engine.lobby.client.ui.action;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.triplea.http.client.lobby.moderator.InfractionLevel;
import org.triplea.http.client.lobby.moderator.PlayerSummary.Infraction;
import org.triplea.java.DateTimeFormatterUtil;

class RecordInfractionDialogTest {

  @BeforeAll
  static void setDateTimeFormattingToUtc() {
    DateTimeFormatterUtil.setDefaultToUtc();
  }

  @Test
  void listsEarlierInfractionsWithDateLevelAndReason() {
    final Infraction infraction =
        Infraction.builder()
            .level(InfractionLevel.HOSTILE)
            .reason("hounding a player")
            .epochMilliDate(Instant.parse("2026-08-01T12:30:00Z").toEpochMilli())
            .build();

    assertThat(RecordInfractionDialog.describeEarlierInfractions(List.of(infraction)))
        .isEqualTo(
            "Infractions in the last 12 months:\n2026-8-1 12:30  HOSTILE: hounding a player");
  }

  @Test
  void saysSoWhenThereAreNoEarlierInfractions() {
    assertThat(RecordInfractionDialog.describeEarlierInfractions(List.of()))
        .isEqualTo("No infractions in the last 12 months.");
  }
}
