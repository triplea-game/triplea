package games.strategy.triplea.image;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.triplea.ResourceLoader;
import games.strategy.triplea.delegate.Die.DieType;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DiceImageFactoryTest {
  @Test
  void onlyDiceThatTheMapHasNoPictureOfAreDrawnAsLines(@TempDir final Path map) throws Exception {
    final Path dice = Files.createDirectories(map.resolve("dice"));
    ImageIO.write(
        new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB),
        "png",
        dice.resolve("3.png").toFile());

    final DiceImageFactory factory = new DiceImageFactory(new ResourceLoader(map), 6);

    assertThat(factory.isDrawnAsLines(3, DieType.MISS)).isFalse();
    assertThat(factory.isDrawnAsLines(3, DieType.HIT)).isTrue();
    assertThat(factory.isDrawnAsLines(4, DieType.MISS)).isTrue();
    assertThat(factory.isDrawnAsLines(7, DieType.MISS)).isTrue();
  }
}
