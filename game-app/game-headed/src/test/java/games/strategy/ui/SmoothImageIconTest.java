package games.strategy.ui;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

final class SmoothImageIconTest {
  private static final int SIZE = 8;

  private final BufferedImage checkerboard = givenCheckerboard();

  @Test
  void blendsPixelsWhenTheDisplayIsScaled() {
    assertThat(Arrays.stream(colorsDrawnAtScale(1.25)))
        .anyMatch(color -> color != black() && color != white());
  }

  @Test
  void drawsTheImageUnchangedWhenTheDisplayIsNotScaled() {
    assertThat(colorsDrawnAtScale(1))
        .isEqualTo(checkerboard.getRGB(0, 0, SIZE, SIZE, null, 0, SIZE));
  }

  @Test
  void leavesTheCallersGraphicsAsItWas() {
    final Graphics2D graphics =
        new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB).createGraphics();
    final Object before = graphics.getRenderingHint(RenderingHints.KEY_INTERPOLATION);

    new SmoothImageIcon(checkerboard).paintIcon(null, graphics, 0, 0);

    assertThat(graphics.getRenderingHint(RenderingHints.KEY_INTERPOLATION)).isEqualTo(before);
  }

  private int[] colorsDrawnAtScale(final double scale) {
    final int size = (int) (SIZE * scale);
    final BufferedImage screen = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D graphics = screen.createGraphics();
    graphics.scale(scale, scale);
    new SmoothImageIcon(checkerboard).paintIcon(null, graphics, 0, 0);
    graphics.dispose();
    return screen.getRGB(0, 0, size, size, null, 0, size);
  }

  private static BufferedImage givenCheckerboard() {
    final BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
    for (int x = 0; x < SIZE; x++) {
      for (int y = 0; y < SIZE; y++) {
        image.setRGB(x, y, (x + y) % 2 == 0 ? black() : white());
      }
    }
    return image;
  }

  private static int black() {
    return Color.BLACK.getRGB();
  }

  private static int white() {
    return Color.WHITE.getRGB();
  }
}
