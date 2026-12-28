package games.strategy.engine.framework.startup.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.framework.startup.mc.HeadedPlayerTypes;
import games.strategy.engine.framework.startup.mc.ServerModel;
import games.strategy.engine.framework.startup.ui.panels.main.game.selector.GameSelectorModel;
import games.strategy.net.IServerMessenger;
import games.strategy.net.Node;
import games.strategy.triplea.settings.ClientSetting;
import java.net.InetAddress;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.sonatype.goodies.prefs.memory.MemoryPreferences;
import org.triplea.swing.SwingAction;

class ServerSetupPanelTest {

  @BeforeEach
  void setUp() {
    ClientSetting.setPreferences(new MemoryPreferences());
  }

  @AfterEach
  void tearDown() {
    ClientSetting.resetPreferences();
  }

  @Test
  void unassignedPlayerIsNotLocalWhenHostIsNamedLikeThePlaceholder() throws Exception {
    final ServerSetupPanel.PlayerRow row = newPlayerRowOnHostNamed("-");
    final Map<String, String> playersToNodes = new HashMap<>();
    playersToNodes.put("Germans", null);

    SwingAction.invokeAndWait(() -> row.update(playersToNodes, Map.of("Germans", true)));

    assertThat(row.getPlayer().getText()).isEqualTo("-");
    assertThat(row.getLocal().isSelected()).isFalse();
    assertThat(row.isSelectedByHostPlayer()).isFalse();
  }

  @Test
  void playerAssignedToHostIsLocal() throws Exception {
    final ServerSetupPanel.PlayerRow row = newPlayerRowOnHostNamed("-");

    SwingAction.invokeAndWait(() -> row.update(Map.of("Germans", "-"), Map.of("Germans", true)));

    assertThat(row.getLocal().isSelected()).isTrue();
    assertThat(row.isSelectedByHostPlayer()).isTrue();
  }

  private static ServerSetupPanel.PlayerRow newPlayerRowOnHostNamed(final String hostName)
      throws InterruptedException {
    final IServerMessenger messenger = mock(IServerMessenger.class);
    when(messenger.getLocalNode())
        .thenReturn(new Node(hostName, InetAddress.getLoopbackAddress(), 3300));
    when(messenger.getHostingAddress()).thenCallRealMethod();
    final ServerModel model = mock(ServerModel.class);
    when(model.getMessenger()).thenReturn(messenger);
    return SwingAction.invokeAndWaitResult(
        () ->
            new ServerSetupPanel(model, mock(GameSelectorModel.class))
            .new PlayerRow(
                "Germans",
                HeadedPlayerTypes.HUMAN_PLAYER,
                List.of(HeadedPlayerTypes.HUMAN_PLAYER),
                List.of("Axis")));
  }
}
