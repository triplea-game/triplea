package games.strategy.triplea.ui.panels.map;

import games.strategy.engine.data.Territory;
import games.strategy.triplea.ui.MouseDetails;
import javax.annotation.Nullable;

/** Hears where the mouse is on the map. */
public interface MapHoverListener {
  /** The mouse has entered the given territory, null if the mouse is in no territory. */
  default void mouseEntered(@Nullable final Territory territory) {}

  default void mouseMoved(@Nullable final Territory territory, final MouseDetails md) {}
}
