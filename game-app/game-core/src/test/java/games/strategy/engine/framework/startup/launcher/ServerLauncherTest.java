package games.strategy.engine.framework.startup.launcher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.framework.IGame;
import games.strategy.engine.framework.IGameModifiedChannel;
import games.strategy.engine.framework.message.PlayerListing;
import games.strategy.engine.framework.startup.mc.IClientChannel;
import games.strategy.engine.framework.startup.mc.IObserverWaitingToJoin;
import games.strategy.engine.framework.startup.mc.ServerModel;
import games.strategy.engine.framework.startup.ui.panels.main.game.selector.GameSelectorModel;
import games.strategy.net.INode;
import games.strategy.net.Messengers;
import games.strategy.net.Node;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import java.net.InetAddress;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.triplea.game.chat.ChatModel;

class ServerLauncherTest extends AbstractClientSettingTestCase {

  /** The client connected before the start, but asked to join only after it. */
  @Test
  void clientThatIsToldToTryAgainAndLeavesIsNotAwaited() {
    ClientSetting.serverStartGameSyncWaitTime.setValue(30);
    final INode client = new Node("client", InetAddress.getLoopbackAddress(), 3301);
    final GameSelectorModel gameSelectorModel = new GameSelectorModel();
    gameSelectorModel.setGameData(TestMapGameData.MINIMAP.getGameData());
    final ServerModel serverModel = mock(ServerModel.class);
    when(serverModel.getChatModel()).thenReturn(mock(ChatModel.class));
    // The second answer keeps the game from running once it is loaded
    when(serverModel.getPlayersToNodeListing())
        .thenReturn(new HashMap<>(Map.of("Russians", "host")))
        .thenReturn(Map.of());
    final IClientChannel clients = mock(IClientChannel.class);
    final Messengers messengers = mock(Messengers.class);
    when(messengers.getChannelBroadcaster(IClientChannel.CHANNEL_NAME)).thenReturn(clients);
    when(messengers.getChannelBroadcaster(IGame.GAME_MODIFICATION_CHANNEL))
        .thenReturn(mock(IGameModifiedChannel.class));
    final ServerLauncher launcher =
        new ServerLauncher(
            Set.of(client),
            messengers,
            gameSelectorModel,
            mock(PlayerListing.class),
            Map.of(),
            serverModel,
            mock(LaunchAction.class),
            null);

    final var launch = CompletableFuture.runAsync(launcher::launch, Thread::startVirtualThread);
    verify(clients, timeout(10_000)).doneSelectingPlayers(any(), any());
    final IObserverWaitingToJoin observer = mock(IObserverWaitingToJoin.class);
    launcher.addObserver(observer, observer, client);
    assertThat(launch).as("the host waits for its client").failsWithin(Duration.ofSeconds(1));

    launcher.connectionLost(client);

    assertThat(launch).succeedsWithin(Duration.ofSeconds(10));
  }
}
