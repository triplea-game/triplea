package games.strategy.triplea.ui.panels.map;

import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ui.MouseDetails;
import java.awt.Graphics2D;
import java.util.List;
import javax.annotation.Nullable;

/** Draws on top of the map. While it is active, it gets the clicks on the map instead of others. */
public interface MapOverlay {
  boolean isActive();

  void paint(Graphics2D graphics, MapRouteDrawer routeDrawer);

  void mouseMoved(@Nullable Territory territory, MouseDetails mouseDetails);

  /** Called when the mouse leaves the map. */
  void mouseExited();

  /**
   * @param units The stack at the mouse, empty if there is none.
   */
  void mouseReleased(List<Unit> units, @Nullable Territory territory, MouseDetails mouseDetails);
}
