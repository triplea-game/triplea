package games.strategy.triplea.settings.lobby;

import games.strategy.triplea.settings.SelectionComponent;
import javax.swing.JComponent;
import lombok.experimental.UtilityClass;

@UtilityClass
public class LobbySelectionViewFactory {

  /**
   * @see LobbySelectionView
   */
  public static SelectionComponent<JComponent> build() {
    final LobbySelectionSwingEventQueue lobbySelectionEventQueue =
        new LobbySelectionSwingEventQueue();

    final LobbySelectionView lobbySelectionView = new LobbySelectionView(lobbySelectionEventQueue);
    lobbySelectionEventQueue.addView(lobbySelectionView);

    final LobbySelectionViewController lobbySelectionViewController =
        new LobbySelectionViewController(lobbySelectionEventQueue);
    lobbySelectionEventQueue.addController(lobbySelectionViewController);

    return lobbySelectionView;
  }
}
