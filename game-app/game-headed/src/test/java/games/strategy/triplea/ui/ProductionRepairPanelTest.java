package games.strategy.triplea.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.triplea.java.collections.IntegerMap;

final class ProductionRepairPanelTest {
  @Test
  void noRepairTabForANationWithoutRepairRules() {
    final GamePlayer china = mock(GamePlayer.class);

    assertThat(
            ProductionRepairPanel.forPurchaseTab(
                china,
                Set.of(china),
                mock(GameData.class),
                Map.of(),
                new IntegerMap<>(),
                new IntegerMap<>(),
                IntegerMap::new,
                () -> {},
                mock(UiContext.class)))
        .isEmpty();
  }
}
