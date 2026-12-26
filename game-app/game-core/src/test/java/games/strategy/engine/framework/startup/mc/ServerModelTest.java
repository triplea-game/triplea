package games.strategy.engine.framework.startup.mc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.framework.startup.launcher.LaunchAction;
import games.strategy.engine.framework.startup.ui.panels.main.game.selector.GameSelectorModel;
import games.strategy.net.INode;
import games.strategy.net.Node;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ServerModelTest extends AbstractClientSettingTestCase {

  /**
   * The relay ignores a player without a name, so the host waits to be let in while its relay is
   * already running. Interrupting that wait makes hosting fail at that point.
   */
  @Test
  @DisplayName("When hosting over the relay fails after the relay started, its port is freed")
  void relayIsStoppedWhenHostCannotJoinIt() throws Exception {
    ClientSetting.useWebsocketTransport.setValue(true);
    final int port = findFreePort();
    final LaunchAction launchAction = mock(LaunchAction.class);
    when(launchAction.getFallbackConnection(any()))
        .thenReturn(Optional.of(ServerConnectionProps.builder().name(" ").port(port).build()));
    final ServerModel serverModel = new ServerModel(new GameSelectorModel(), launchAction);
    final AtomicBoolean hosting = new AtomicBoolean(true);

    final Thread hostingThread = new Thread(() -> hosting.set(serverModel.initialize()));
    hostingThread.start();
    await().atMost(Duration.ofSeconds(10)).until(() -> canConnectTo(port));
    hostingThread.interrupt();
    hostingThread.join(10_000);

    assertThat(hosting).isFalse();
    await().atMost(Duration.ofSeconds(5)).until(() -> canListenOn(port));
  }

  @Test
  void clientTakesOnlyAFreeCountryAndReleasesOnlyItsOwn() throws Exception {
    final LaunchAction launchAction = mock(LaunchAction.class);
    when(launchAction.getFallbackConnection(any()))
        .thenReturn(
            Optional.of(ServerConnectionProps.builder().name("host").port(findFreePort()).build()));
    final AtomicReference<IServerStartupRemote.ServerModelView> requestsOfClients =
        new AtomicReference<>();
    when(launchAction.getStartupRemote(any()))
        .thenAnswer(
            invocation -> {
              requestsOfClients.set(invocation.getArgument(0));
              return mock(IServerStartupRemote.class);
            });
    final GameSelectorModel gameSelectorModel = new GameSelectorModel();
    gameSelectorModel.setGameData(TestMapGameData.MINIMAP.getGameData());
    final ServerModel serverModel = new ServerModel(gameSelectorModel, launchAction);
    final INode first = new Node("first", InetAddress.getLoopbackAddress(), 1);
    final INode second = new Node("second", InetAddress.getLoopbackAddress(), 2);
    assertThat(serverModel.initialize()).isTrue();
    try {
      serverModel.releasePlayer("Russians");

      requestsOfClients.get().takePlayer(first, "Russians");
      requestsOfClients.get().takePlayer(second, "Russians");
      requestsOfClients.get().takePlayer(second, "Italians");
      requestsOfClients.get().releasePlayer(second, "Russians");
      assertThat(serverModel.getPlayersToNodeListing())
          .containsExactlyInAnyOrderEntriesOf(Map.of("Russians", "first", "Italians", "host"));

      requestsOfClients.get().releasePlayer(first, "Russians");
      requestsOfClients.get().takePlayer(second, "Russians");
      assertThat(serverModel.getPlayersToNodeListing()).containsEntry("Russians", "second");
    } finally {
      serverModel.cancel();
    }
  }

  /** On a bot, every player can do this, and an enabled country is free. */
  @Test
  void enablingACountryAgainDoesNotTakeItFromItsPlayer() throws Exception {
    final LaunchAction launchAction = mock(LaunchAction.class);
    when(launchAction.shouldMinimizeExpensiveAiUse()).thenReturn(true);
    when(launchAction.getFallbackConnection(any()))
        .thenReturn(
            Optional.of(ServerConnectionProps.builder().name("bot").port(findFreePort()).build()));
    final AtomicReference<IServerStartupRemote.ServerModelView> requestsOfClients =
        new AtomicReference<>();
    when(launchAction.getStartupRemote(any()))
        .thenAnswer(
            invocation -> {
              requestsOfClients.set(invocation.getArgument(0));
              return mock(IServerStartupRemote.class);
            });
    final GameSelectorModel gameSelectorModel = new GameSelectorModel();
    final GameData gameData = TestMapGameData.MINIMAP.getGameData();
    gameData
        .getPlayerList()
        .addPlayerId(new GamePlayer("Swiss", true, true, "Human", false, gameData));
    gameSelectorModel.setGameData(gameData);
    final ServerModel serverModel = new ServerModel(gameSelectorModel, launchAction);
    final INode first = new Node("first", InetAddress.getLoopbackAddress(), 1);
    assertThat(serverModel.initialize()).isTrue();
    try {
      assertThat(serverModel.getPlayersAllowedToBeDisabled()).containsExactly("Swiss");
      final IServerStartupRemote.ServerModelView requests = requestsOfClients.get();
      requests.takePlayer(first, "Swiss");
      requests.takePlayer(first, "Russians");

      requests.enablePlayer("Swiss");
      requests.enablePlayer("Russians");
      requests.disablePlayer("Russians");
      assertThat(serverModel.getPlayersToNodeListing())
          .containsEntry("Swiss", "first")
          .containsEntry("Russians", "first");

      requests.disablePlayer("Swiss");
      assertThat(serverModel.getPlayersToNodeListing()).containsEntry("Swiss", "bot");
      requests.enablePlayer("Swiss");
      assertThat(serverModel.getPlayersToNodeListing()).containsEntry("Swiss", null);
    } finally {
      serverModel.cancel();
    }
  }

  private static int findFreePort() throws IOException {
    try (ServerSocket socket = new ServerSocket(0)) {
      return socket.getLocalPort();
    }
  }

  private static boolean canConnectTo(final int port) {
    try (Socket socket = new Socket("localhost", port)) {
      return socket.isConnected();
    } catch (final IOException e) {
      return false;
    }
  }

  private static boolean canListenOn(final int port) {
    try (ServerSocket socket = new ServerSocket(port)) {
      return socket.isBound();
    } catch (final IOException e) {
      return false;
    }
  }
}
