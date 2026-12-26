package games.strategy.triplea;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Collections;
import org.junit.jupiter.api.Test;

/** Unit tests for the {@link ResourceLoader} class when running the game Headed. */
final class HeadedResourceLoaderTest {
  private final ResourceLoader resourceLoader = new ResourceLoader(Collections.emptyList());

  @Test
  void canLoadImage() {
    // TODO: Extract these image files and dirs to centralized constants
    var image = resourceLoader.loadBufferedImage("launch_screens/triplea-logo.png");
    assertThat(image).isPresent();
  }
}
