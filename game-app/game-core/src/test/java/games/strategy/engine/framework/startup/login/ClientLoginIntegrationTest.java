package games.strategy.engine.framework.startup.login;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import games.strategy.net.ClientMessenger;
import games.strategy.net.CouldNotLogInException;
import games.strategy.net.DefaultObjectStreamFactory;
import games.strategy.net.IClientMessenger;
import games.strategy.net.IConnectionLogin;
import games.strategy.net.ILoginValidator;
import games.strategy.net.IServerMessenger;
import games.strategy.net.TestServerMessenger;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NonNls;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.triplea.domain.data.SystemId;

final class ClientLoginIntegrationTest {
  @NonNls private static final String PASSWORD = "password";
  @NonNls private static final String OTHER_PASSWORD = "otherPassword";

  private IServerMessenger serverMessenger;
  private int serverPort;
  private final AtomicInteger wrongPasswordDelays = new AtomicInteger();

  @BeforeEach
  void setUp() throws Exception {
    serverMessenger = newServerMessenger();
    serverPort = serverMessenger.getLocalNode().getSocketAddress().getPort();
  }

  private IServerMessenger newServerMessenger() throws Exception {
    final IServerMessenger serverMessenger = new TestServerMessenger();
    serverMessenger.setAcceptNewConnections(true);
    serverMessenger.setLoginValidator(newLoginValidator(serverMessenger));
    return serverMessenger;
  }

  private ILoginValidator newLoginValidator(final IServerMessenger serverMessenger) {
    return new ClientLoginValidator(
        serverMessenger, PASSWORD, wrongPasswordDelays::incrementAndGet);
  }

  @AfterEach
  void tearDown() {
    serverMessenger.shutDown();
  }

  private static ClientLogin newClientLogin(final String password) {
    return new ClientLogin(
        new ClientLoginUi() {
          @Override
          public String promptForPassword() {
            return password;
          }

          @Override
          public void showAlreadyLoggedIn(final String assignedName) {}
        });
  }

  private IClientMessenger newClientMessenger(final IConnectionLogin connectionLogin)
      throws Exception {
    return new ClientMessenger(
        "localhost",
        serverPort,
        "client",
        SystemId.of("system-id"),
        new DefaultObjectStreamFactory(),
        connectionLogin);
  }

  @Nested
  final class LoginTest {
    @Test
    void shouldSucceedWhenPasswordMatches() {
      final IConnectionLogin connectionLogin = newClientLogin(PASSWORD);

      assertDoesNotThrow(() -> newClientMessenger(connectionLogin).shutDown());
      assertThat(wrongPasswordDelays).hasValue(0);
    }

    @Test
    void shouldFailWhenPasswordDoesNotMatch() {
      final IConnectionLogin connectionLogin = newClientLogin(OTHER_PASSWORD);

      assertThrows(
          CouldNotLogInException.class, () -> newClientMessenger(connectionLogin).shutDown());
      assertThat(wrongPasswordDelays).hasValue(1);
    }
  }
}
