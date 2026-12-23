package games.strategy.triplea.ui.unit.scroller;

import java.awt.Dimension;
import java.awt.Point;
import java.util.List;
import java.util.stream.IntStream;
import javax.annotation.Nonnull;
import lombok.Builder;
import lombok.ToString;

/**
 * Calculates where to draw unit avatar images.The unit avatar images are for all images in a
 * territory, a stack of units, we draw these images with an offset from one another, this
 * calculator computes those offset values.
 */
@Builder
@ToString
public class AvatarCoordinateCalculator {
  @Nonnull private final Integer renderingWidth;
  @Nonnull private final Integer renderingHeight;
  @Nonnull private final List<Dimension> unitImageSizes;

  /**
   * Returns draw coordinates for each unit image in proper rendering order. Images are centered in
   * evenly spaced columns and all rest on the bottom of the rendering area.
   */
  List<Point> computeDrawCoordinates() {
    final int horizontalSpacing = renderingWidth / (unitImageSizes.size() + 1);

    return IntStream.range(0, unitImageSizes.size())
        .mapToObj(
            i -> {
              final Dimension imageSize = unitImageSizes.get(i);
              return new Point(
                  (i + 1) * horizontalSpacing - imageSize.width / 2,
                  renderingHeight - imageSize.height);
            })
        .toList();
  }
}
