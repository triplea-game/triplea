package games.strategy.net;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.framework.startup.login.ClientLoginValidator;
import java.io.IOException;
import java.io.Serializable;
import java.net.InetAddress;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.triplea.domain.data.SystemId;
import org.triplea.http.client.web.socket.client.connections.GameToLobbyConnection;

@Timeout(30)
class LobbyBanCheckTest {
  private final GameToLobbyConnection lobby = mock(GameToLobbyConnection.class);
  private final List<Serializable> messagesToHost = new CopyOnWriteArrayList<>();
  private TestServerMessenger host;

  @BeforeEach
  void setUp() throws Exception {
    host = new TestServerMessenger();
    host.setLoginValidator(new ClientLoginValidator(host, null));
    host.setGameToLobbyConnection(lobby);
    host.addMessageListener((message, from) -> messagesToHost.add(message));
    host.setAcceptNewConnections(true);
  }

  @AfterEach
  void tearDown() {
    host.shutDown();
  }

  private IClientMessenger join(final String name) throws Exception {
    return join(name, mock(IConnectionLogin.class));
  }

  private IClientMessenger join(final String name, final IConnectionLogin login) throws Exception {
    return new ClientMessenger(
        "localhost",
        host.getLocalNode().getSocketAddress().getPort(),
        name,
        SystemId.of("system-id"),
        new DefaultObjectStreamFactory(),
        login);
  }

  @Test
  void gameContinuesWhileTheLobbyIsSlow() throws Exception {
    // The first player joins before the game is in the lobby, so only the second is looked up.
    host.setGameToLobbyConnection(null);
    final IClientMessenger player = join("player");
    host.setGameToLobbyConnection(lobby);
    final CountDownLatch lobbyAsked = new CountDownLatch(1);
    final CountDownLatch lobbyAnswers = new CountDownLatch(1);
    when(lobby.isPlayerBanned(any()))
        .thenAnswer(
            invocation -> {
              lobbyAsked.countDown();
              return !lobbyAnswers.await(20, TimeUnit.SECONDS);
            });
    final CompletableFuture<Void> secondPlayer =
        CompletableFuture.runAsync(
            () -> {
              try {
                join("second-player");
              } catch (final Exception e) {
                throw new IllegalStateException(e);
              }
            });
    lobbyAsked.await();

    player.send("move", host.getLocalNode());

    await().until(() -> messagesToHost.contains("move"));
    assertThat(secondPlayer).isNotDone();
    lobbyAnswers.countDown();
    secondPlayer.join();
  }

  @Test
  void playerBannedFromTheLobbyIsRefusedUntilTheBanEnds() throws Exception {
    when(lobby.isPlayerBanned(any())).thenReturn(true, false);

    assertThatThrownBy(() -> join("player")).hasMessageContaining("banned");
    await().ignoreExceptions().until(() -> join("player").isConnected());
  }

  @Test
  void bannedPlayerWhoKeepsConnectingDoesNotKeepTheLobbyBusy() {
    when(lobby.isPlayerBanned(any())).thenReturn(true);

    for (int i = 0; i < 3; i++) {
      assertThatThrownBy(() -> join("player")).hasMessageContaining("banned");
    }

    verify(lobby, times(1)).isPlayerBanned(any());
  }

  @Test
  void banReportedDuringTheLoginIsRespected() throws Exception {
    final IConnectionLogin login = mock(IConnectionLogin.class);
    when(login.getProperties(any()))
        .thenAnswer(
            invocation -> {
              host.addLobbyBan(InetAddress.getByName("localhost"));
              return Map.of();
            });

    assertThatThrownBy(() -> join("player", login)).hasMessageContaining("banned");
    assertThatThrownBy(() -> join("player")).hasMessageContaining("banned");
  }

  @Test
  void banReportedWhileTheLobbyIsAskedIsKept() {
    when(lobby.isPlayerBanned(any()))
        .thenAnswer(
            invocation -> {
              host.addLobbyBan(InetAddress.getByName("localhost"));
              return false;
            });

    assertThatThrownBy(() -> join("player")).hasMessageContaining("banned");
  }

  @Test
  void playerWhoComesBackDoesNotNeedTheLobbyAgain() throws Exception {
    when(lobby.isPlayerBanned(any()))
        .thenReturn(false)
        .thenThrow(new IllegalStateException("lobby is down"));

    join("player").shutDown();

    assertThat(join("player").isConnected()).isTrue();
  }

  @Test
  void hostStillAcceptsPlayersAfterAnErrorFromTheLobby() throws Exception {
    when(lobby.isPlayerBanned(any()))
        .thenThrow(new IllegalStateException("lobby is down"))
        .thenReturn(false);

    assertThatThrownBy(() -> join("player")).isInstanceOf(IOException.class);
    assertThat(join("player").isConnected()).isTrue();
  }
}
