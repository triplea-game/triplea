package games.strategy.engine.framework.startup.mc;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import games.strategy.engine.framework.startup.launcher.IServerReady;
import java.net.SocketException;
import org.junit.jupiter.api.Test;

class ClientModelNotifyServerReadyTest {

  @Test
  void notifyServerReadyToleratesLostConnection() {
    final IServerReady lostConnection =
        () -> {
          throw new RuntimeException(
              "Exception on remote", new SocketException("Connection reset"));
        };

    assertThatCode(() -> ClientModel.notifyServerReady(lostConnection::clientReady))
        .doesNotThrowAnyException();
  }

  @Test
  void notifyServerReadyPropagatesOtherFailures() {
    final RuntimeException failure =
        new RuntimeException("Exception on remote", new IllegalStateException("bug"));
    final IServerReady failing =
        () -> {
          throw failure;
        };

    assertThatThrownBy(() -> ClientModel.notifyServerReady(failing::clientReady)).isSameAs(failure);
  }
}
