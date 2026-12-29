package games.strategy.triplea.ui.panels.map;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Dimension;
import java.awt.Rectangle;
import org.junit.jupiter.api.Test;

class BattleZoomTest {
  private static final Dimension VIEW = new Dimension(1000, 800);
  private static final Rectangle SMALL = new Rectangle(10, 10, 40, 40);
  private static final Rectangle MEDIUM = new Rectangle(10, 10, 500, 100);
  private static final Rectangle LARGE = new Rectangle(10, 10, 4000, 100);

  private final BattleZoom zoom = new BattleZoom();

  @Test
  void theTerritoryFitsBesideItsCard() {
    assertThat(zoom.zoomIn(0.5, VIEW, MEDIUM)).isEqualTo(0.8);
    assertThat(zoom.zoomIn(0.8, VIEW, SMALL)).isEqualTo(1.25);
  }

  @Test
  void theMapIsNeverFurtherOutThanThePlayerHadIt() {
    zoom.zoomIn(0.5, VIEW, SMALL);

    assertThat(zoom.zoomIn(1.25, VIEW, LARGE)).isEqualTo(0.5);
    assertThat(new BattleZoom().zoomIn(1.8, VIEW, SMALL)).isEqualTo(1.8);
  }

  @Test
  void thePlayerGetsTheOldScaleBackOnce() {
    zoom.zoomIn(0.5, VIEW, MEDIUM);
    zoom.zoomIn(0.8, VIEW, SMALL);

    assertThat(zoom.zoomBack(1.25)).hasValue(0.5);
    assertThat(zoom.zoomBack(1.25)).isEmpty();
  }

  @Test
  void aScaleThePlayerChoseSinceIsKept() {
    zoom.zoomIn(0.5, VIEW, SMALL);
    assertThat(zoom.zoomBack(0.9)).isEmpty();

    zoom.zoomIn(0.5, VIEW, SMALL);
    zoom.zoomIn(0.9, VIEW, SMALL);
    assertThat(zoom.zoomBack(1.25)).hasValue(0.9);
  }
}
