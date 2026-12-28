package games.strategy.engine.framework.startup.ui.panels.main;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.framework.startup.ui.SetupPanel;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class MainPanelBuilderTest {
  /// Otherwise a cancelled Play by Forum game leaves its topic in the game data, and a Play by
  // Email
  /// game started from it posts its turns there.
  @Test
  void gameDataIsLeftAloneWhenNoGameStarts() {
    final SetupPanel setupPanel = mock(SetupPanel.class);
    when(setupPanel.getLauncher()).thenReturn(Optional.empty());
    final HeadedServerSetupModel model = mock(HeadedServerSetupModel.class);
    when(model.getPanel()).thenReturn(setupPanel);

    MainPanelBuilder.getMainPanelLaunchAction(model).accept(mock(MainPanel.class));

    verify(setupPanel, never()).postStartGame();
  }
}
