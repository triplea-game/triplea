package games.strategy.engine.framework.startup.launcher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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

  private final INode client = new Node("client", InetAddress.getLoopbackAddress(), 3301);
  private final ServerModel serverModel = mock(ServerModel.class);
  private ServerLauncher launcher;

  /** Returns once the launch has sent the game and waits for the client. */
  private CompletableFuture<Void> launch() {
    ClientSetting.serverStartGameSyncWaitTime.setValue(30);
    final GameSelectorModel gameSelectorModel = new GameSelectorModel();
    gameSelectorModel.setGameData(TestMapGameData.MINIMAP.getGameData());
    when(serverModel.getChatModel()).thenReturn(mock(ChatModel.class));
    // The second answer keeps the game from running once it is loaded
    when(serverModel.getPlayersToNodeListing())
        .thenReturn(new HashMap<>(Map.of("Russians", "host")))
        .thenReturn(Map.of());
    final Messengers messengers = mock(Messengers.class);
    launcher =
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
    verify(messengers, timeout(10_000))
        .sendChannelMessage(
            eq(IClientChannel.CHANNEL_NAME), any(IClientChannel.DoneSelectingPlayersMessage.class));
    return launch;
  }

  /** The client connected before the start, but asked to join only after it. */
  @Test
  void clientThatIsToldToTryAgainAndLeavesIsNotAwaited() {
    final var launch = launch();
    launcher.addObserver(mock(IObserverWaitingToJoin.class), client);
    assertThat(launch).as("the host waits for its client").failsWithin(Duration.ofSeconds(1));

    launcher.connectionLost(client);

    assertThat(launch).succeedsWithin(Duration.ofSeconds(10));
  }

  /** Someone without the map is asked about the download first, and doesn't ask to join. */
  @Test
  void launchGoesOnWhenSomeoneWhoConnectedDuringItLeaves() {
    final var launch = launch();

    launcher.connectionLost(new Node("late", InetAddress.getLoopbackAddress(), 3302));

    assertThat(launch).as("the host waits for its client").failsWithin(Duration.ofSeconds(1));
    launcher.connectionLost(client);
    assertThat(launch).succeedsWithin(Duration.ofSeconds(10));
  }

  @Test
  void launchIsAbortedWhenAPlayerLeftBeforeItBegan() {
    final var launch = launch();
    when(serverModel.getPlayersToNodeListing()).thenReturn(Map.of("Russians", "gone"));

    launcher.connectionLost(new Node("gone", InetAddress.getLoopbackAddress(), 3302));

    assertThat(launch).succeedsWithin(Duration.ofSeconds(10));
  }

  @Test
  void hostIsToldThatAGameCannotGoOverARelay() {
    final GameSelectorModel gameSelectorModel = new GameSelectorModel();
    // Its map is not installed, so nobody could load it from text
    gameSelectorModel.setGameData(TestMapGameData.MINIMAP.getGameData());
    final ServerModel serverModel = mock(ServerModel.class);
    when(serverModel.getPlayersToNodeListing())
        .thenReturn(new HashMap<>(Map.of("Russians", "host")));
    final Messengers messengers = mock(Messengers.class);
    when(messengers.sendsJson()).thenReturn(true);
    final LaunchAction launchAction = mock(LaunchAction.class);

    new ServerLauncher(
            Set.of(),
            messengers,
            gameSelectorModel,
            mock(PlayerListing.class),
            Map.of(),
            serverModel,
            launchAction,
            null)
        .launch();

    verify(launchAction).handleError(contains("can't be played over a relay"));
    verify(launchAction, timeout(10_000)).onGameInterrupt();
    verify(messengers, never()).sendChannelMessage(any(), any());
  }
}
