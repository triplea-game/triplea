package games.strategy.triplea.ui.panels.map;

import java.awt.Dimension;
import java.awt.Rectangle;
import java.util.Optional;
import javax.annotation.Nullable;

/** How far to zoom in on each of the battles that are played in a row, and back afterwards. */
final class BattleZoom {
  /** Leaves room for the card and the neighbors. */
  private static final double PART_OF_VIEW = 0.4;

  private static final double LARGEST_SCALE = 1.25;

  private @Nullable Double scaleOfPlayer;
  private double lastScale;

  /** Never further out than the player had it. */
  double zoomIn(final double currentScale, final Dimension view, final Rectangle territory) {
    if (scaleOfPlayer == null || !isLastScale(currentScale)) {
      scaleOfPlayer = currentScale;
    }
    final double fits =
        PART_OF_VIEW
            * Math.min(
                view.getWidth() / Math.max(1, territory.width),
                view.getHeight() / Math.max(1, territory.height));
    lastScale = Math.max(scaleOfPlayer, Math.min(LARGEST_SCALE, fits));
    return lastScale;
  }

  /** Empty when there is nothing to undo, such as when the player zoomed since. */
  Optional<Double> zoomBack(final double currentScale) {
    final Optional<Double> before =
        Optional.ofNullable(scaleOfPlayer).filter(any -> isLastScale(currentScale));
    scaleOfPlayer = null;
    return before;
  }

  // the map rounds the smallest scale that fills the view
  private boolean isLastScale(final double currentScale) {
    return Math.abs(currentScale - lastScale) < 0.005;
  }
}
