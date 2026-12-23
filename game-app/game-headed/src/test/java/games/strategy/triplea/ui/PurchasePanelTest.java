package games.strategy.triplea.ui;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.properties.GameProperties;
import games.strategy.triplea.Constants;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class PurchasePanelTest {
  @Nested
  class GetOverbuyWarning {
    private final GameProperties properties = new GameProperties(new GameData());

    @Test
    void saysUnplacedUnitsAreKeptWhenTheyLive() {
      properties.set(Constants.UNPLACED_UNITS_LIVE, true);

      assertThat(PurchasePanel.getOverbuyWarning(12, 8, properties))
          .contains("purchased 12 units", "only place 8", "kept for a later turn");
    }

    @Test
    void saysUnplacedUnitsAreLostWhenTheyDoNotLive() {
      properties.set(Constants.UNPLACED_UNITS_LIVE, false);

      assertThat(PurchasePanel.getOverbuyWarning(12, 8, properties))
          .contains("purchased 12 units", "only place 8", "lost without a refund");
    }
  }
}
