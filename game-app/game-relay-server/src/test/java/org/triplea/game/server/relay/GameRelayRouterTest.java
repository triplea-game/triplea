package org.triplea.game.server.relay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.google.gson.Gson;
import java.net.InetAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.IntStream;
import javax.annotation.Nullable;
import javax.websocket.CloseReason;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.triplea.game.server.relay.RelayControl.BootPayload;
import org.triplea.game.server.relay.RelayControl.JoinPayload;
import org.triplea.game.server.relay.RelayControl.MemberInfo;
import org.triplea.game.server.relay.RelayControl.WelcomePayload;
import org.triplea.http.client.web.socket.MessageEnvelope;
import org.triplea.web.socket.OutgoingMessage;
import org.triplea.web.socket.WebSocketSession;

/** What the relay does with input from clients it cannot trust, without a network. */
class GameRelayRouterTest {
  private static final Gson GSON = new Gson();

  private final GameRelayRouter router = new GameRelayRouter();

  @Test
  @DisplayName("Messages from one sender are sent on in the order they came")
  void gameMessagesKeepTheirOrder() {
    final FakeSession host = join("game", "host");
    final FakeSession client = join("game", "client");

    IntStream.range(0, 500).forEach(i -> router.handleMessage(client, gameMessage(null, "" + i)));

    assertThat(host.payloads(GameRelayEnvelope.TYPE_GAME))
        .isEqualTo(IntStream.range(0, 500).mapToObj(String::valueOf).toList());
  }

  @ParameterizedTest
  @ValueSource(strings = {"WELCOME", "MEMBER_JOINED", "MEMBER_LEFT", "made-up"})
  @NullSource
  @DisplayName("A client cannot send other clients the messages that only the relay may send")
  void messageOfRelayOnlyTypeIsNotForwarded(@Nullable final String type) {
    final FakeSession host = join("game", "host");
    final FakeSession client = join("game", "client");
    final int receivedBefore = host.received.size();

    router.handleMessage(client, new GameRelayEnvelope("game", null, null, type, "{}"));

    assertThat(host.received).hasSize(receivedBefore);
  }

  @Test
  @DisplayName("A forwarded message names its real sender and game, whatever the client claimed")
  void forgedSenderAndGameAreReplaced() {
    final FakeSession host = join("game", "host");
    final FakeSession client = join("game", "client");
    final FakeSession otherGame = join("other-game", "other");

    router.handleMessage(
        client,
        new GameRelayEnvelope(
            "other-game", null, host.nodeId(), GameRelayEnvelope.TYPE_GAME, "payload"));

    final GameRelayEnvelope received = host.received.get(host.received.size() - 1);
    assertThat(received.from()).isEqualTo(client.nodeId());
    assertThat(received.gameId()).isEqualTo("game");
    assertThat(otherGame.payloads(GameRelayEnvelope.TYPE_GAME)).isEmpty();
  }

  @Test
  @DisplayName("A name already taken in the game gets a suffix, so no client can pass as another")
  void duplicateNamesAreMadeUnique() {
    join("game", "Dan");
    join("game", "Dan");
    final FakeSession third = join("game", "Dan");

    assertThat(third.welcome().members())
        .extracting(MemberInfo::name)
        .containsExactly("Dan", "Dan (1)", "Dan (2)");
  }

  @Test
  @DisplayName("The limits on strangers are lifted for whoever has joined, and for nobody else")
  void joiningAdmits() {
    final FakeSession stranger = new FakeSession();
    router.handleMessage(stranger, gameMessage(null, "x"));

    assertThat(join("game", "host").admitted).isTrue();
    assertThat(stranger.admitted).isFalse();
  }

  @Test
  @DisplayName("A second JOIN on the same connection is ignored")
  void secondJoinIsIgnored() {
    final FakeSession session = join("game", "host");

    router.handleMessage(session, joinMessage("game", "again"));
    router.handleMessage(session, joinMessage("other-game", "again"));

    assertThat(router.memberCount("game")).isEqualTo(1);
    assertThat(router.memberCount("other-game")).isZero();
  }

  @ParameterizedTest
  @ValueSource(strings = {"{}", "null", "{\"playerName\":\" \"}", "not json"})
  @NullSource
  @DisplayName("A JOIN without a player name is ignored")
  void joinWithoutNameIsIgnored(@Nullable final String payload) {
    router.handleMessage(
        new FakeSession(),
        new GameRelayEnvelope("game", null, null, GameRelayEnvelope.TYPE_JOIN, payload));

    assertThat(router.memberCount("game")).isZero();
  }

  @Test
  @DisplayName("A JOIN handled after its connection closed does not leave a member behind")
  void joinFromClosedSessionIsIgnored() {
    final FakeSession session = new FakeSession();
    session.open = false;
    router.onDisconnect(session);

    router.handleMessage(session, joinMessage("game", "gone"));

    assertThat(router.memberCount("game")).isZero();
  }

  @Test
  @DisplayName("When the host leaves, the others are disconnected and the game can be hosted anew")
  void hostLeavingEndsTheGame() {
    final FakeSession host = join("game", "host");
    final FakeSession client = join("game", "client");

    router.onDisconnect(host);

    await().until(() -> !client.isOpen());
    assertThat(router.memberCount("game")).isZero();
    assertThat(join("game", "new host").welcome().host()).isTrue();
  }

  @Test
  @DisplayName("Only the host can boot or ban")
  void bootFromClientIsIgnored() {
    final FakeSession host = join("game", "host");
    final FakeSession client = join("game", "client");

    router.handleMessage(client, bootMessage(host.nodeId(), true));

    assertThat(router.memberCount("game")).isEqualTo(2);
    assertThat(router.isIpBanned(host.getRemoteAddress())).isFalse();
  }

  @Test
  @DisplayName("A host cannot boot a member of another game")
  void bootDoesNotCrossGames() {
    final FakeSession host = join("game", "host");
    final FakeSession other = join("other-game", "other");

    router.handleMessage(host, bootMessage(other.nodeId(), true));

    assertThat(router.memberCount("other-game")).isEqualTo(1);
    assertThat(router.isIpBanned(other.getRemoteAddress())).isFalse();
  }

  @Test
  @DisplayName("A stranger who sends message after message does not fill the log")
  void strangerDoesNotFillTheLog() {
    final Logger logger = (Logger) LoggerFactory.getLogger(GameRelayRouter.class);
    final Level level = logger.getLevel();
    logger.setLevel(Level.INFO);
    final ListAppender<ILoggingEvent> logged = new ListAppender<>();
    logged.start();
    logger.addAppender(logged);
    try {
      final FakeSession stranger = new FakeSession();

      IntStream.range(0, 1000).forEach(i -> router.handleMessage(stranger, gameMessage(null, "x")));

      assertThat(logged.list).hasSize(60);
    } finally {
      logger.detachAppender(logged);
      logger.setLevel(level);
    }
  }

  private FakeSession join(final String gameId, final String name) {
    final FakeSession session = new FakeSession();
    router.handleMessage(session, joinMessage(gameId, name));
    return session;
  }

  private static GameRelayEnvelope joinMessage(final String gameId, final String name) {
    return new GameRelayEnvelope(
        gameId, null, null, GameRelayEnvelope.TYPE_JOIN, GSON.toJson(new JoinPayload(name)));
  }

  private static GameRelayEnvelope gameMessage(@Nullable final String to, final String payload) {
    return new GameRelayEnvelope(null, to, null, GameRelayEnvelope.TYPE_GAME, payload);
  }

  private static GameRelayEnvelope bootMessage(final String targetNodeId, final boolean ban) {
    return new GameRelayEnvelope(
        null,
        null,
        null,
        GameRelayEnvelope.TYPE_BOOT,
        GSON.toJson(new BootPayload(targetNodeId, ban)));
  }

  /** Records what the relay sends to one connection. */
  private static final class FakeSession implements WebSocketSession {
    private final String id = "session-" + System.identityHashCode(this);
    private final List<GameRelayEnvelope> received = new CopyOnWriteArrayList<>();
    private volatile boolean open = true;
    private volatile boolean admitted = false;

    @Override
    public boolean isOpen() {
      return open;
    }

    @Override
    public InetAddress getRemoteAddress() {
      return InetAddress.getLoopbackAddress();
    }

    @Override
    public void close(final CloseReason closeReason) {
      open = false;
    }

    @Override
    public void sendText(final String text) {
      received.add(GSON.fromJson(text, MessageEnvelope.class).getPayload(GameRelayEnvelope.class));
    }

    @Override
    public void send(final OutgoingMessage message) {
      sendText(message.toString());
    }

    @Override
    public String getId() {
      return id;
    }

    @Override
    public void admit() {
      admitted = true;
    }

    WelcomePayload welcome() {
      return GSON.fromJson(payloads(GameRelayEnvelope.TYPE_WELCOME).get(0), WelcomePayload.class);
    }

    String nodeId() {
      return welcome().nodeId();
    }

    List<String> payloads(final String type) {
      return received.stream()
          .filter(envelope -> type.equals(envelope.type()))
          .map(GameRelayEnvelope::payload)
          .toList();
    }
  }
}
