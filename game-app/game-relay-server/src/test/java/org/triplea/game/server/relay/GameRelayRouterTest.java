package org.triplea.game.server.relay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.google.gson.Gson;
import java.util.stream.IntStream;
import javax.annotation.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.triplea.game.server.relay.RelayControl.BootPayload;
import org.triplea.game.server.relay.RelayControl.JoinPayload;
import org.triplea.game.server.relay.RelayControl.MemberInfo;

/** What the relay does with input from clients it cannot trust, without a network. */
class GameRelayRouterTest {
  private static final Gson GSON = new Gson();

  private final GameRelayRouter router = new GameRelayRouter();

  @Test
  @DisplayName("Messages from one sender are sent on in the order they came")
  void gameMessagesKeepTheirOrder() {
    final FakeSession host = join("game", "host");
    final FakeSession client = join("game", "client");

    IntStream.range(0, 500).forEach(i -> client.says(router, gameMessage(null, "" + i)));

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

    client.says(router, new GameRelayEnvelope("game", null, null, type, "{}"));

    assertThat(host.received).hasSize(receivedBefore);
  }

  @Test
  @DisplayName("A forwarded message names its real sender and game, whatever the client claimed")
  void forgedSenderAndGameAreReplaced() {
    final FakeSession host = join("game", "host");
    final FakeSession client = join("game", "client");
    final FakeSession otherGame = join("other-game", "other");

    client.says(
        router,
        new GameRelayEnvelope(
            "other-game", null, host.nodeId(), GameRelayEnvelope.TYPE_GAME, "payload"));

    final GameRelayEnvelope received = host.received.get(host.received.size() - 1);
    assertThat(received.from()).isEqualTo(client.nodeId());
    assertThat(received.gameId()).isEqualTo("game");
    assertThat(otherGame.payloads(GameRelayEnvelope.TYPE_GAME)).isEmpty();
  }

  @Test
  @DisplayName("Without passes too, a draining relay takes new players but no new games")
  void draining() {
    join("game", "host");
    router.startDraining();

    final FakeSession newHost = new FakeSession("10.0.0.1");
    newHost.says(router, joinMessage("other-game", "host"));
    join("game", "guest");

    await().until(() -> newHost.closeReason != null);
    assertThat(router.gameCount()).isEqualTo(1);
    assertThat(router.memberCount("game")).isEqualTo(2);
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
    final FakeSession stranger = new FakeSession("127.0.0.1");
    stranger.says(router, gameMessage(null, "x"));

    assertThat(join("game", "host").admitted).isTrue();
    assertThat(stranger.admitted).isFalse();
  }

  @Test
  @DisplayName("A second JOIN on the same connection is ignored")
  void secondJoinIsIgnored() {
    final FakeSession session = join("game", "host");

    session.says(router, joinMessage("game", "again"));
    session.says(router, joinMessage("other-game", "again"));

    assertThat(router.memberCount("game")).isEqualTo(1);
    assertThat(router.memberCount("other-game")).isZero();
  }

  @ParameterizedTest
  @ValueSource(strings = {"{}", "null", "{\"playerName\":\" \"}", "not json"})
  @NullSource
  @DisplayName("A JOIN without a player name is ignored")
  void joinWithoutNameIsIgnored(@Nullable final String payload) {
    new FakeSession("127.0.0.1")
        .says(
            router,
            new GameRelayEnvelope("game", null, null, GameRelayEnvelope.TYPE_JOIN, payload));

    assertThat(router.memberCount("game")).isZero();
  }

  /** Releases from before there were versions send only a name. */
  @Test
  @DisplayName("A player whose messages are older than the host's reads what to do")
  void playerOlderThanTheHostIsRefused() {
    final FakeSession host = join("game", "host");
    final FakeSession player = new FakeSession("10.0.0.2");

    player.says(
        router,
        new GameRelayEnvelope(
            "game", null, null, GameRelayEnvelope.TYPE_JOIN, "{'playerName':'player'}"));

    await().until(() -> !player.open);
    assertThat(player.closeReason)
        .isEqualTo(
            "This game is hosted with a newer version of TripleA. Update TripleA to join it.");
    assertThat(player.received).isEmpty();
    assertThat(host.received).as("only its own welcome").hasSize(1);
    assertThat(router.memberCount("game")).isEqualTo(1);
  }

  @Test
  @DisplayName("A JOIN handled after its connection closed does not leave a member behind")
  void joinFromClosedSessionIsIgnored() {
    final FakeSession session = new FakeSession("127.0.0.1");
    session.open = false;
    router.onDisconnect(session);

    session.says(router, joinMessage("game", "gone"));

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

    client.says(router, bootMessage(host.nodeId(), true));

    assertThat(router.memberCount("game")).isEqualTo(2);
    join("game", "from the same address");
    assertThat(router.memberCount("game")).isEqualTo(3);
  }

  @Test
  @DisplayName("A host cannot boot a member of another game")
  void bootDoesNotCrossGames() {
    final FakeSession host = join("game", "host");
    final FakeSession other = join("other-game", "other");

    host.says(router, bootMessage(other.nodeId(), true));

    assertThat(router.memberCount("other-game")).isEqualTo(1);
    join("other-game", "from the same address");
    assertThat(router.memberCount("other-game")).isEqualTo(2);
  }

  @Test
  @DisplayName("A ban by a host keeps the address out of that game, and of no other")
  void banAppliesToOneGame() {
    final FakeSession host = join("game", "host");
    join("other-game", "other host");
    final FakeSession target = join("game", "target");

    host.says(router, bootMessage(target.nodeId(), true));
    final FakeSession again = join("game", "again");
    join("other-game", "again");

    await().until(() -> "You have been banned".equals(target.closeReason));
    await().until(() -> "You have been banned".equals(again.closeReason));
    assertThat(router.memberCount("game")).isEqualTo(1);
    assertThat(router.memberCount("other-game")).isEqualTo(2);
  }

  @Test
  @DisplayName("A ban outlasts the game, for a host who lost the connection and hosts it again")
  void banOutlastsTheGame() {
    final FakeSession host = joinFrom("10.0.0.1", "game", "host");
    final FakeSession target = joinFrom("10.0.0.2", "game", "target");
    host.says(router, bootMessage(target.nodeId(), true));
    router.onDisconnect(host);

    joinFrom("10.0.0.1", "game", "host");
    joinFrom("10.0.0.2", "game", "target");

    assertThat(router.memberCount("game")).isEqualTo(1);
  }

  @Test
  @DisplayName("A ban of an IPv6 address covers its /64, and no more")
  void banCoversNetwork() {
    final FakeSession host = join("game", "host");
    final FakeSession target = joinFrom("2001:db8::1", "game", "target");
    host.says(router, bootMessage(target.nodeId(), true));

    joinFrom("2001:db8::2:2", "game", "target");
    joinFrom("2001:db8:0:1::1", "game", "neighbour");

    assertThat(router.memberCount("game")).isEqualTo(2);
  }

  @Test
  @DisplayName("A relay without a lobby key lets any number join from one address, without a pass")
  void openRelayHasNoLimitPerAddress() {
    IntStream.range(0, 50).forEach(i -> join("game", "player"));

    assertThat(router.memberCount("game")).isEqualTo(50);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "c29tZSBiYXNlNjQ+/w==",
        "{\"text\":\"a \\\"quoted\\\" \\\\ word\",\"list\":[1,2]}",
        "\u0000\u0001\b\t\n\u000b\f\r\u001f\u007f",
        "<html attribute='value' & more>",
        "\u00e9 \u00df \u07ff\u0800 \u2028\u2029 \uffff \uD83D\uDE00"
      })
  @DisplayName("Clients read what was sent, whatever characters it has")
  void anyText(final String text) {
    final FakeSession host = join("game", "host");
    final FakeSession client = join("game", "client");

    client.says(router, gameMessage(null, text));

    assertThat(host.payloads(GameRelayEnvelope.TYPE_GAME)).containsExactly(text);
  }

  @ParameterizedTest
  @ValueSource(strings = {"<", "=", "\"", "\\", "\n", "\b", "\u0001", "\u00e9", "\u2028", "x"})
  @DisplayName("Whatever characters our client sends, the message is short enough to be passed on")
  void messagesOfOurClientDoNotGrow(final String character) {
    final FakeSession host = join("game", "host");
    final FakeSession client = join("game", "client");

    client.says(router, gameMessage(null, character.repeat(10_000)));

    assertThat(host.payloads(GameRelayEnvelope.TYPE_GAME)).hasSize(1);
    assertThat(router.memberCount("game")).isEqualTo(2);
  }

  @Test
  @DisplayName("Characters such as '<' are passed on as they are, not as seven others")
  void charactersThatHtmlUsesStayShort() {
    final FakeSession host = join("game", "host");
    final FakeSession client = join("game", "client");

    router.handleMessage(client, gameMessage(null, "<=>&'".repeat(2000)), 10_200);

    assertThat(host.payloads(GameRelayEnvelope.TYPE_GAME)).hasSize(1);
  }

  @Test
  @DisplayName("A message's signature is passed on unchanged")
  void signatureIsPassedOn() {
    final FakeSession host = join("game", "host");
    final FakeSession client = join("game", "client");

    client.says(
        router,
        new GameRelayEnvelope(
            null, null, null, GameRelayEnvelope.TYPE_GAME, "payload", "signature"));

    assertThat(host.received.get(host.received.size() - 1).signature()).isEqualTo("signature");
  }

  /** JSON can be written so that one character of a message becomes seven when it is passed on. */
  @Test
  @DisplayName("Whoever sends messages that would grow when they are passed on is disconnected")
  void growingMessage() {
    final FakeSession host = join("game", "host");
    final FakeSession client = join("game", "client");

    router.handleMessage(client, gameMessage(null, "\u0001".repeat(2000)), 2200);

    await()
        .until(
            () -> "Your game sent a message that cannot be passed on".equals(client.closeReason));
    assertThat(host.payloads(GameRelayEnvelope.TYPE_GAME)).isEmpty();
    assertThat(router.memberCount("game")).isEqualTo(1);
  }

  @Test
  @DisplayName("A game ID that is too long to send with every message is refused")
  void longGameId() {
    join("g".repeat(101), "host");

    assertThat(router.gameCount()).isZero();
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
      final FakeSession stranger = new FakeSession("127.0.0.1");

      IntStream.range(0, 1000).forEach(i -> stranger.says(router, gameMessage(null, "x")));

      assertThat(logged.list).hasSize(60);
    } finally {
      logger.detachAppender(logged);
      logger.setLevel(level);
    }
  }

  private FakeSession join(final String gameId, final String name) {
    return joinFrom("127.0.0.1", gameId, name);
  }

  private FakeSession joinFrom(final String address, final String gameId, final String name) {
    final FakeSession session = new FakeSession(address);
    session.says(router, joinMessage(gameId, name));
    return session;
  }

  private static GameRelayEnvelope joinMessage(final String gameId, final String name) {
    return new GameRelayEnvelope(
        gameId,
        null,
        null,
        GameRelayEnvelope.TYPE_JOIN,
        GSON.toJson(new JoinPayload(name, null, 1)));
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
}
