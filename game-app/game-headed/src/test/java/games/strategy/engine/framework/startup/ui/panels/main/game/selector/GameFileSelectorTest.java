package games.strategy.engine.framework.startup.ui.panels.main.game.selector;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class GameFileSelectorTest {
  @Test
  void removesColonFromGameTitleBeforeAddingSaveExtension() {
    final var date = LocalDate.of(2026, 12, 31);
    assertThat(GameFileSelector.formatGameName("Star Trek: Dilithium War", date))
        .isEqualTo("2026-12-31-Star-Trek-Dilithium-War.tsvg");
  }

  @Test
  void preservesDateAndSpacingForOrdinaryGameTitles() {
    final var date = LocalDate.of(2026, 1, 2);
    assertThat(GameFileSelector.formatGameName("World War II", date))
        .isEqualTo("2026-1-2-World-War-II.tsvg");
  }
}
