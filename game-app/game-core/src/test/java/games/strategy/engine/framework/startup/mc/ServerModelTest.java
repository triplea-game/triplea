package games.strategy.engine.framework.startup.mc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.framework.startup.launcher.LaunchAction;
import games.strategy.engine.framework.startup.ui.panels.main.game.selector.GameSelectorModel;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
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
