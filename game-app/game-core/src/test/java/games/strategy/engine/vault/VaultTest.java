package games.strategy.engine.vault;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.net.ClientMessenger;
import games.strategy.net.IMessenger;
import games.strategy.net.IServerMessenger;
import games.strategy.net.MessengerTestUtils;
import games.strategy.net.Messengers;
import games.strategy.net.Node;
import games.strategy.net.TestServerMessenger;
import java.io.IOException;
import java.net.InetAddress;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.triplea.domain.data.SystemId;

/**
 * Comment(KG): This test is broken, If you run each test individually they all work, but when
 * running all test in the class some will fail. This is because the lifecycle of the
 * UnifiedMessenger (and internal classes such as NioReader/Writer) are broken. The UnifiedMessenger
 * will create a new ThreadPool with each instantiation, and this pool is never shutdown.
 */
class VaultTest {
  private IServerMessenger serverMessenger;
  private IMessenger clientMessenger;
  private Vault clientVault;
  private Vault serverVault;

  @BeforeEach
  void setUp() throws IOException {
    serverMessenger = new TestServerMessenger();
    serverMessenger.setAcceptNewConnections(true);
    final int serverPort = serverMessenger.getLocalNode().getSocketAddress().getPort();
    clientMessenger =
        new ClientMessenger("localhost", serverPort, "client1", SystemId.of("system-id"));
    serverVault = newVault(serverMessenger);
    clientVault = newVault(clientMessenger);
  }

  private static Vault newVault(final IMessenger messenger) {
    final Messengers messengers = new Messengers(messenger);
    Vault.registerHandlers(messengers);
    return new Vault(messengers);
  }

  @AfterEach
  void tearDown() {
    MessengerTestUtils.shutDownQuietly(serverMessenger);
    MessengerTestUtils.shutDownQuietly(clientMessenger);
  }

  @Test
  void testLocal() throws Exception {
    final IServerMessenger messenger = mock(IServerMessenger.class);
    when(messenger.newGameMessenger(any())).thenCallRealMethod();
    when(messenger.getLocalNode()).thenReturn(new Node("dummy", InetAddress.getLocalHost(), 0));
    final Vault vault = newVault(messenger);
    final byte[] data = new byte[] {0, 1, 2, 3, 4, 5};
    final VaultId id = vault.lock(data);
    vault.unlock(id);
    assertArrayEquals(data, vault.get(id));
    vault.release(id);
  }

  @Test
  void unlockOfValueFromBeforeJoiningIsIgnored() throws Exception {
    final Messengers messenger = mock(Messengers.class);
    when(messenger.getLocalNode()).thenReturn(new Node("observer", InetAddress.getLocalHost(), 1));
    final Vault vault = new Vault(messenger);
    final var channel = ArgumentCaptor.forClass(Vault.IRemoteVault.class);
    verify(messenger).registerChannelSubscriber(channel.capture(), any());
    final VaultId id = new VaultId(new Node("host", InetAddress.getLocalHost(), 0));

    channel.getValue().unlock(id, new byte[] {1, 2, 3, 4, 5, 6, 7, 8});

    assertFalse(vault.knowsAbout(id));
  }

  @Test
  void testServerLock() throws NotUnlockedException {
    final byte[] data = new byte[] {0, 1, 2, 3, 4, 5};
    final VaultId id = lockOnceTheClientListens(data);
    serverVault.unlock(id);
    clientVault.waitForIdToUnlock(id, 1000);
    assertTrue(clientVault.isUnlocked(id));
    assertArrayEquals(data, clientVault.get(id));
    assertArrayEquals(serverVault.get(id), clientVault.get(id));
    serverVault.release(id);
  }

  @Test
  void releasedValueIsForgottenOnEveryNode() {
    final VaultId id = lockOnceTheClientListens(new byte[] {0, 1, 2});

    serverVault.release(id);

    await().until(() -> !clientVault.knowsAbout(id));
    assertFalse(serverVault.knowsAbout(id));
  }

  /** A client's registration takes a moment to reach the host. */
  private VaultId lockOnceTheClientListens(final byte[] data) {
    return await()
        .until(
            () -> {
              final VaultId id = serverVault.lock(data);
              clientVault.waitForId(id, 200);
              return id;
            },
            clientVault::knowsAbout);
  }

  @Test
  void onlyTheNodeThatLockedAValueCanReleaseIt() {
    final VaultId id = serverVault.lock(new byte[] {0, 1, 2});

    assertThrows(IllegalArgumentException.class, () -> clientVault.release(id));
    assertTrue(serverVault.knowsAbout(id));
  }

  @Test
  void testJoin() {
    final byte[] data = new byte[] {0, 1, 2, 3, 4, 5};
    final byte[] joined = Vault.joinDataAndKnown(data);
    assertArrayEquals(
        new byte[] {0xC, 0xA, 0xF, 0xE, 0xB, 0xA, 0xB, 0xE, 0, 1, 2, 3, 4, 5}, joined);
  }
}
