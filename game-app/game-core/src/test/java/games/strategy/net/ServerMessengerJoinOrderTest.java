package games.strategy.net;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import games.strategy.engine.framework.GameRunner;
import games.strategy.net.nio.ServerQuarantineConversation;
import java.io.Serializable;
import java.net.InetSocketAddress;
import java.nio.channels.SocketChannel;
import java.nio.channels.spi.SelectorProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ServerMessengerJoinOrderTest {
  private static final int PLAYERS = 8;
  private static final int ROUNDS = 500;

  private TestServerMessenger host;

  @BeforeEach
  void setUp() throws Exception {
    System.setProperty(GameRunner.TRIPLEA_HEADLESS, "true");
    host = new TestServerMessenger();
  }

  @AfterEach
  void tearDown() {
    System.clearProperty(GameRunner.TRIPLEA_HEADLESS);
    host.shutDown();
  }

  @Test
  void playersCanJoinAndLeaveAtTheSameTime() {
    final AtomicInteger connected = new AtomicInteger();
    host.addConnectionChangeListener(
        new IConnectionChangeListener() {
          @Override
          public void connectionAdded(final INode to) {
            connected.incrementAndGet();
          }

          @Override
          public void connectionRemoved(final INode to) {
            connected.decrementAndGet();
          }
        });

    final List<CompletableFuture<Void>> players =
        IntStream.range(0, PLAYERS)
            .mapToObj(player -> CompletableFuture.runAsync(() -> joinAndLeaveRepeatedly(player)))
            .toList();

    players.forEach(CompletableFuture::join);
    assertThat(connected).hasValue(0);
    assertThat(host.isModerator(join("last", 1))).isTrue();
  }

  @Test
  void bansAndMutesEndWhenTheirModeratorLeaves() {
    final INode moderator = join("moderator", 1);
    join("muted", 2);
    host.banPlayer("192.0.2.9", null);
    assertThat(host.toggleMute("muted")).contains(true);

    host.removeConnection(moderator);

    assertThat(host.isPlayerBanned("192.0.2.9", null)).isFalse();
    assertThat(host.isMuted(new Node("muted", new InetSocketAddress("192.0.2.1", 2)))).isFalse();
  }

  @Test
  void playerWhoLeftDuringTheLoginIsRemoved() throws Exception {
    final List<String> changes = new ArrayList<>();
    host.addConnectionChangeListener(
        new IConnectionChangeListener() {
          @Override
          public void connectionAdded(final INode to) {
            changes.add("added " + to.getName());
          }

          @Override
          public void connectionRemoved(final INode to) {
            changes.add("removed " + to.getName());
          }
        });

    final SocketChannel channel = connection(new InetSocketAddress("192.0.2.1", 1));
    channel.close();

    finishLogin("player", channel);

    assertThat(host.getNodes()).containsExactly(host.getLocalNode());
    assertThat(changes).containsExactly("added player", "removed player");
  }

  @Test
  void hostReceivesItsOwnMessages() {
    final AtomicReference<Serializable> received = new AtomicReference<>();
    host.addMessageListener((message, from) -> received.set(message));

    host.send("mute", host.getLocalNode());

    assertThat(received).hasValue("mute");
  }

  @Test
  void moderatorsCannotBeMuted() {
    join("moderator", 1);

    assertThat(host.toggleMute("moderator")).isEmpty();
  }

  private void joinAndLeaveRepeatedly(final int player) {
    for (int round = 0; round < ROUNDS; round++) {
      host.removeConnection(join("player" + player, 1000 + player));
    }
  }

  private INode join(final String name, final int port) {
    final var address = new InetSocketAddress("192.0.2.1", port);
    finishLogin(name, connection(address));
    return new Node(name, address);
  }

  private static SocketChannel connection(final InetSocketAddress address) {
    final SocketChannel channel =
        mock(
            SocketChannel.class,
            withSettings()
                .useConstructor(SelectorProvider.provider())
                .defaultAnswer(RETURNS_DEEP_STUBS));
    when(channel.socket().getRemoteSocketAddress()).thenReturn(address);
    return channel;
  }

  private void finishLogin(final String name, final SocketChannel channel) {
    final ServerQuarantineConversation login = mock(ServerQuarantineConversation.class);
    when(login.getRemoteName()).thenReturn(name);
    host.socketUnquarantined(channel, login);
  }
}
