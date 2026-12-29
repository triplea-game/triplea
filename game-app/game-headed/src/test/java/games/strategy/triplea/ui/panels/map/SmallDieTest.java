package games.strategy.triplea.ui.panels.map;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Point;
import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.function.IntPredicate;
import java.util.stream.IntStream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class SmallDieTest {
  private static final int SIZE = 100;
  private static final IntPredicate DARK = rgb -> rgb >>> 24 == 255 && (rgb & 0xFF) < 60;
  private static final IntPredicate WHITE = rgb -> rgb == 0xFFFFFFFF;

  @ParameterizedTest
  @ValueSource(ints = {0, 1, 2, 3, 4, 5, 6})
  void aSixSidedDieHasSeparatePips(final int number) {
    assertThat(countSpots(draw(number, 6), DARK)).isEqualTo(number);
  }

  @ParameterizedTest
  @CsvSource({"2, 1", "7, 1", "11, 2", "12, 2"})
  void aDieWithMoreSidesHasItsNumberWithinItsEdge(final int number, final int digits) {
    final BufferedImage image = draw(number, 12);

    assertThat(countSpots(image, WHITE)).isEqualTo(digits);
    assertThat(IntStream.range(0, SIZE * SIZE))
        .filteredOn(i -> WHITE.test(image.getRGB(i % SIZE, i / SIZE)))
        .allSatisfy(
            i -> {
              assertThat(image.getRGB(i % SIZE - 3, i / SIZE) >>> 24).isEqualTo(255);
              assertThat(image.getRGB(i % SIZE + 3, i / SIZE) >>> 24).isEqualTo(255);
            });
  }

  private static BufferedImage draw(final int number, final int diceSides) {
    final BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
    SmallDie.draw(image.createGraphics(), number, diceSides, 0, 0, SIZE);
    return image;
  }

  private static int countSpots(final BufferedImage image, final IntPredicate color) {
    final boolean[][] seen = new boolean[SIZE][SIZE];
    int spots = 0;
    for (int i = 0; i < SIZE * SIZE; i++) {
      final Deque<Point> open = new ArrayDeque<>(List.of(new Point(i % SIZE, i / SIZE)));
      boolean found = false;
      while (!open.isEmpty()) {
        final Point p = open.pop();
        if (p.x < 0
            || p.y < 0
            || p.x >= SIZE
            || p.y >= SIZE
            || seen[p.x][p.y]
            || !color.test(image.getRGB(p.x, p.y))) {
          continue;
        }
        seen[p.x][p.y] = true;
        found = true;
        for (final int step : new int[] {-1, 1}) {
          open.push(new Point(p.x + step, p.y));
          open.push(new Point(p.x, p.y + step));
        }
      }
      if (found) {
        spots++;
      }
    }
    return spots;
  }
}
