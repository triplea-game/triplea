package games.strategy.triplea.ui.unit.scroller;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Dimension;
import java.util.List;
import org.junit.jupiter.api.Test;

class AvatarPanelFactoryTest {
  private static final int DEFAULT_HEIGHT = 48;

  @Test
  void renderingHeightFitsTallestUnitImage() {
    final List<Dimension> sizes = List.of(new Dimension(48, 48), new Dimension(60, 80));

    assertThat(AvatarPanelFactory.computeRenderingHeight(sizes, DEFAULT_HEIGHT)).isEqualTo(80);
  }

  @Test
  void renderingHeightIsAtLeastTheDefaultUnitHeight() {
    final List<Dimension> sizes = List.of(new Dimension(20, 20));

    assertThat(AvatarPanelFactory.computeRenderingHeight(sizes, DEFAULT_HEIGHT))
        .isEqualTo(DEFAULT_HEIGHT);
  }
}
