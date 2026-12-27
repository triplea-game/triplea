package games.strategy.triplea.ui.panels.map;

import games.strategy.engine.data.Territory;
import games.strategy.triplea.ui.MouseDetails;

/**
 * Waits for a click on a territory. Add it only while the player must click: a {@link MapOverlay}
 * gets no clicks as long as there is one. Use a {@link MapHoverListener} to only follow the mouse.
 */
public interface MapSelectionListener extends MapHoverListener {
  void territorySelected(Territory territory, MouseDetails md);
}
