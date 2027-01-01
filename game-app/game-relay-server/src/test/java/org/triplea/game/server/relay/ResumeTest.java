package org.triplea.game.server.relay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.google.gson.Gson;
import java.time.Duration;
import java.util.List;
import java.util.stream.IntStream;
import javax.annotation.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.triplea.game.server.relay.RelayControl.BootPayload;
import org.triplea.game.server.relay.RelayControl.JoinPayload;
import org.triplea.game.server.relay.RelayControl.ReceivedPayload;
import org.triplea.game.server.relay.RelayControl.ResumePayload;

/** What the relay does for a member whose connection breaks. */
class ResumeTest {
  private static final Gson GSON = new Gson();
  private static final Duration NEVER = Duration.ofDays(1);
  private static final long PLENTY = 100_000_000;

  private GameRelayRouter router = newRouter(NEVER, NEVER.multipliedBy(2), PLENTY);

  private static GameRelayRouter newRouter(
      final Duration awayUnnoticed, final Duration maxAway, final long maxKeptBytes) {
    return new GameRelayRouter(null, JoinProof::isValid, awayUnnoticed, maxAway, maxKeptBytes);
  }

  @Test
  @DisplayName("A member who is back in time gets what it missed, and nobody else notices")
  void missedMessagesFollow() {
    final FakeSession host = join("host");
    final FakeSession guest = join("guest");
    host.says(router, gameMessage(null, "1"));
    host.says(router, gameMessage(null, "2, lost on its way"));
    guest.breakConnection(router);
    host.says(router, gameMessage(guest.nodeId(), "3"));
    host.says(router, gameMessage(null, "4"));
    final int receivedByHost = host.received.size();

    final FakeSession back = resume(guest, 1);

    assertThat(back.received.get(0).type()).isEqualTo(GameRelayEnvelope.TYPE_RESUMED);
    assertThat(back.payloads(GameRelayEnvelope.TYPE_GAME))
        .containsExactly("2, lost on its way", "3", "4");
    assertThat(back.admitted).isTrue();
    host.says(router, gameMessage(null, "5"));
    assertThat(back.payloads(GameRelayEnvelope.TYPE_GAME)).endsWith("4", "5");
    back.says(router, gameMessage(null, "from the guest"));
    assertThat(host.received).hasSize(receivedByHost + 1);
    assertThat(host.received.get(receivedByHost).from()).isEqualTo(guest.nodeId());
  }

  @Test
  @DisplayName("The relay tells a member who is back how many of its messages have arrived")
  void countOfArrivedMessages() {
    final FakeSession host = join("host");
    final FakeSession guest = join("guest");
    IntStream.range(0, 3).forEach(i -> guest.says(router, gameMessage(null, "" + i)));
    // Does not count
    guest.says(router, message(GameRelayEnvelope.TYPE_RECEIVED, new ReceivedPayload(0)));
    guest.breakConnection(router);

    final FakeSession back = resume(guest, 0);

    assertThat(received(back, GameRelayEnvelope.TYPE_RESUMED)).containsExactly(3L);
    assertThat(host.payloads(GameRelayEnvelope.TYPE_GAME)).containsExactly("0", "1", "2");
  }

  @Test
  @DisplayName("A member can be back before the relay notices, and the old connection is closed")
  void resumeBeforeTheRelayNotices() {
    final FakeSession host = join("host");
    final FakeSession guest = join("guest");

    final FakeSession back = resume(guest, 0);

    await().until(() -> !guest.isOpen());
    guest.says(router, gameMessage(null, "too late, and will be sent again"));
    router.onDisconnect(guest);
    back.says(router, gameMessage(null, "new"));
    assertThat(host.payloads(GameRelayEnvelope.TYPE_GAME)).containsExactly("new");
    assertThat(router.memberCount("game")).isEqualTo(2);
  }

  @Test
  @DisplayName("The host can be back too, and the game goes on")
  void hostIsBack() {
    final FakeSession host = join("host");
    final FakeSession guest = join("guest");
    host.breakConnection(router);
    guest.says(router, gameMessage(host.nodeId(), "missed"));

    // It has seen the guest join
    final FakeSession back = resume(host, 1);
    back.says(router, message(GameRelayEnvelope.TYPE_BOOT, new BootPayload(guest.nodeId(), false)));

    assertThat(back.payloads(GameRelayEnvelope.TYPE_GAME)).containsExactly("missed");
    await().until(() -> "Removed by host".equals(guest.closeReason));
  }

  @Test
  @DisplayName(
      "After some seconds the others learn that a member is away, and then that it is back")
  void othersAreTold() {
    router = newRouter(Duration.ofMillis(100), NEVER, PLENTY);
    final FakeSession host = join("host");
    final FakeSession guest = join("guest");
    guest.breakConnection(router);

    await().until(() -> !host.payloads(GameRelayEnvelope.TYPE_MEMBER_AWAY).isEmpty());
    assertThat(host.payloads(GameRelayEnvelope.TYPE_MEMBER_BACK)).isEmpty();
    resume(guest, 0);

    assertThat(host.payloads(GameRelayEnvelope.TYPE_MEMBER_AWAY))
        .containsExactly("{\"nodeId\":\"" + guest.nodeId() + "\"}")
        .isEqualTo(host.payloads(GameRelayEnvelope.TYPE_MEMBER_BACK));
  }

  @Test
  @DisplayName("A member who stays away is removed, and cannot come back that way")
  void placeIsGivenUp() {
    router = newRouter(Duration.ZERO, Duration.ofMillis(300), PLENTY);
    final FakeSession host = join("host");
    final FakeSession guest = join("guest");
    guest.breakConnection(router);
    assertThat(router.memberCount("game")).isEqualTo(2);

    await().until(() -> router.memberCount("game") == 1);

    assertThat(host.payloads(GameRelayEnvelope.TYPE_MEMBER_LEFT)).hasSize(1);
    awaitRefused(resume(guest, 0));
  }

  @Test
  @DisplayName("If the host stays away, the game ends for the others")
  void hostStaysAway() {
    router = newRouter(Duration.ZERO, Duration.ofMillis(300), PLENTY);
    final FakeSession host = join("host");
    final FakeSession guest = join("guest");

    host.breakConnection(router);

    await().until(() -> "The host left the game".equals(guest.closeReason));
    assertThat(router.gameCount()).isZero();
  }

  @Test
  @DisplayName("Being away again is a new minute, which the first loss does not cut short")
  void awayTwice() throws InterruptedException {
    router = newRouter(Duration.ZERO, Duration.ofMillis(600), PLENTY);
    join("host");
    final FakeSession guest = join("guest");
    guest.breakConnection(router);
    Thread.sleep(400);
    final FakeSession back = resume(guest, 0);
    back.breakConnection(router);
    Thread.sleep(400);

    assertThat(router.memberCount("game")).isEqualTo(2);
    await().until(() -> router.memberCount("game") == 1);
  }

  @Test
  @DisplayName("Nobody gets a place without its secret")
  void wrongToken() {
    final FakeSession host = join("host");
    final FakeSession guest = join("guest");
    guest.breakConnection(router);

    for (final String token : new String[] {null, "", guest.nodeId()}) {
      final FakeSession stranger = new FakeSession("127.0.0.1");
      stranger.says(router, message(GameRelayEnvelope.TYPE_RESUME, new ResumePayload(token, 0)));
      awaitRefused(stranger);
    }
    assertThat(host.received).hasSize(2);
    assertThat(router.memberCount("game")).isEqualTo(2);
  }

  @Test
  @DisplayName("A member who missed more than the relay keeps is removed, not left with a gap")
  void missedTooMuch() {
    final FakeSession host = join("host");
    final FakeSession guest = join("guest");
    guest.breakConnection(router);
    IntStream.range(0, 5).forEach(i -> host.says(router, gameMessage(null, "x".repeat(900_000))));

    awaitRefused(resume(guest, 0));

    assertThat(host.payloads(GameRelayEnvelope.TYPE_MEMBER_LEFT)).hasSize(1);
    assertThat(router.memberCount("game")).isEqualTo(1);
  }

  @Test
  @DisplayName("What a member confirms makes room, so a long game can still be resumed")
  void confirmedMessagesMakeRoom() {
    final FakeSession host = join("host");
    final FakeSession guest = join("guest");
    for (int i = 1; i <= 20; i++) {
      host.says(router, gameMessage(null, "x".repeat(900_000)));
      guest.says(router, message(GameRelayEnvelope.TYPE_RECEIVED, new ReceivedPayload(i)));
    }
    guest.breakConnection(router);
    host.says(router, gameMessage(null, "missed"));

    assertThat(resume(guest, 20).payloads(GameRelayEnvelope.TYPE_GAME)).containsExactly("missed");
  }

  @Test
  @DisplayName("If all games together keep too much, whoever keeps the most can't come back")
  void limitForAllGames() {
    router = newRouter(NEVER, NEVER.multipliedBy(2), 1_000_000);
    final FakeSession host = join("host");
    final FakeSession small = join("small");
    final FakeSession large = join("large");
    small.breakConnection(router);
    large.breakConnection(router);
    host.says(router, gameMessage(small.nodeId(), "x".repeat(300_000)));

    IntStream.range(0, 3)
        .forEach(i -> host.says(router, gameMessage(large.nodeId(), "x".repeat(300_000))));

    awaitRefused(resume(large, 0));
    // It has seen the other guest join
    assertThat(resume(small, 1).payloads(GameRelayEnvelope.TYPE_GAME)).hasSize(1);
  }

  @Test
  @DisplayName("The relay confirms what arrives from time to time")
  void relayConfirms() {
    join("host");
    final FakeSession guest = join("guest");

    IntStream.range(0, 10).forEach(i -> guest.says(router, gameMessage(null, "x".repeat(30_000))));

    assertThat(received(guest, GameRelayEnvelope.TYPE_RECEIVED)).containsExactly(3L, 6L, 9L);
  }

  @Test
  @DisplayName("A ban also holds for a member who is away")
  void bannedWhileAway() {
    final FakeSession host = joinFrom("10.0.0.1", "host");
    final FakeSession guest = joinFrom("10.0.0.2", "guest");
    final FakeSession other = joinFrom("10.0.0.3", "other");
    guest.breakConnection(router);
    host.says(router, message(GameRelayEnvelope.TYPE_BOOT, new BootPayload(guest.nodeId(), true)));

    awaitRefused(resume(guest, 1));

    other.breakConnection(router);
    final FakeSession fromBannedAddress = resumeFrom("10.0.0.2", other, 0);
    await().until(() -> "You have been banned".equals(fromBannedAddress.closeReason));
    assertThat(router.memberCount("game")).isEqualTo(1);
  }

  private FakeSession join(final String name) {
    return joinFrom("127.0.0.1", name);
  }

  private FakeSession joinFrom(final String address, final String name) {
    final FakeSession session = new FakeSession(address);
    session.says(
        router,
        new GameRelayEnvelope(
            "game",
            null,
            null,
            GameRelayEnvelope.TYPE_JOIN,
            GSON.toJson(new JoinPayload(name, null, 1))));
    return session;
  }

  private FakeSession resume(final FakeSession lost, final long received) {
    return resumeFrom("127.0.0.1", lost, received);
  }

  private FakeSession resumeFrom(
      final String address, final FakeSession lost, final long received) {
    final FakeSession session = new FakeSession(address);
    session.says(
        router,
        message(
            GameRelayEnvelope.TYPE_RESUME,
            new ResumePayload(lost.welcome().resumeToken(), received)));
    return session;
  }

  private static void awaitRefused(final FakeSession session) {
    await().until(() -> session.closeReason != null);
    assertThat(session.closeReason).isEqualTo("Your connection was interrupted for too long");
    assertThat(session.received).isEmpty();
  }

  private static List<Long> received(final FakeSession session, final String type) {
    return session.payloads(type).stream()
        .map(payload -> GSON.fromJson(payload, ReceivedPayload.class).received())
        .toList();
  }

  private static GameRelayEnvelope gameMessage(@Nullable final String to, final String payload) {
    return new GameRelayEnvelope(null, to, null, GameRelayEnvelope.TYPE_GAME, payload);
  }

  private static GameRelayEnvelope message(final String type, final Object payload) {
    return new GameRelayEnvelope(null, null, null, type, GSON.toJson(payload));
  }
}
