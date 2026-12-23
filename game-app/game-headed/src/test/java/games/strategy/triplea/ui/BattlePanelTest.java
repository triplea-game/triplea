package games.strategy.triplea.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.awt.Dimension;
import org.junit.jupiter.api.Test;

final class BattlePanelTest {
  @Test
  void shouldAllowBattleWindowToShrinkBelowContentFitSize() {
    final Dimension contentFitSize = new Dimension(1508, 900);

    assertNotEquals(BattlePanel.MINIMUM_BATTLE_WINDOW_DEFAULT_WIDTH, contentFitSize.width);
    assertNotEquals(BattlePanel.MINIMUM_BATTLE_WINDOW_DEFAULT_HEIGHT, contentFitSize.height);

    final Dimension minimumSize = BattlePanel.getMinimumBattleWindowSize(contentFitSize);

    assertEquals(
        new Dimension(
            BattlePanel.MINIMUM_BATTLE_WINDOW_DEFAULT_WIDTH,
            BattlePanel.MINIMUM_BATTLE_WINDOW_DEFAULT_HEIGHT),
        minimumSize);
  }

  @Test
  void keepMinimumWindowDimensionWhenSmallerThanDefault() {
    final Dimension contentFitSize = new Dimension(760, 570);

    final Dimension minimumSize = BattlePanel.getMinimumBattleWindowSize(contentFitSize);

    assertEquals(contentFitSize, minimumSize);
  }

  @Test
  void firstBattleGrowsWindowToFitContent() {
    final Dimension contentFitSize = new Dimension(1508, 900);

    assertThat(BattlePanel.getBattleWindowSize(new Dimension(0, 0), contentFitSize, null))
        .isEqualTo(contentFitSize);
  }

  @Test
  void nextBattleKeepsSizeOfShrunkenWindow() {
    final Dimension contentFitSize = new Dimension(1508, 900);
    final Dimension shrunkenSize = new Dimension(1000, 700);

    assertThat(
            BattlePanel.getBattleWindowSize(
                shrunkenSize, contentFitSize, new Dimension(contentFitSize)))
        .isEqualTo(shrunkenSize);
  }

  @Test
  void largerIconsGrowOnlyTheDimensionThatIsTooSmall() {
    final Dimension userSize = new Dimension(1000, 1200);
    final Dimension previousContentFitSize = new Dimension(1508, 900);
    final Dimension contentFitSize = new Dimension(1800, 1000);

    assertThat(BattlePanel.getBattleWindowSize(userSize, contentFitSize, previousContentFitSize))
        .isEqualTo(new Dimension(1800, 1200));
  }
}
