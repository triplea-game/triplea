package org.triplea.game.server.relay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.google.gson.Gson;
import java.security.KeyPair;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.triplea.game.server.relay.RelayControl.BootPayload;
import org.triplea.game.server.relay.RelayControl.ChallengePayload;
import org.triplea.game.server.relay.RelayControl.JoinPayload;
import org.triplea.game.server.relay.RelayControl.MemberInfo;
import org.triplea.game.server.relay.RelayControl.ProofPayload;
import org.triplea.http.client.lobby.game.relay.Ed25519;
import org.triplea.http.client.lobby.game.relay.JoinPass;
import org.triplea.http.client.lobby.game.relay.JoinPassSigner;
import org.triplea.http.client.lobby.game.relay.JoinPassVerifier;

/** Whom a relay with a lobby key lets into which game, without a network. */
class JoinWithPassTest {
  private static final Gson GSON = new Gson();
  private static final String NO_PASS =
      "No valid pass for this game. Join it again from the lobby.";
  private static final String REPLACED = "You joined again from another connection";
  private static final String DRAINING =
      "This server is about to restart and takes no new games. Start again from the lobby.";

  private final KeyPair lobbyKeys = Ed25519.generateKeyPair();
  private final JoinPassSigner lobby =
      new JoinPassSigner(lobbyKeys.getPrivate(), lobbyKeys.getPublic());
  private final KeyPair playerKeys = Ed25519.generateKeyPair();
  private final GameRelayRouter router =
      new GameRelayRouter(new JoinPassVerifier(List.of(lobbyKeys.getPublic())));

  @Test
  @DisplayName("Game, name and host come from the pass, whatever the client says")
  void passDecidesWhoJoinsWhat() {
    final FakeSession host = joinAsHost("10.0.0.1", "game", "Dan");
    final FakeSession session = new FakeSession("10.0.0.2");
    session.says(
        router,
        new GameRelayEnvelope(
            "other-game",
            null,
            null,
            GameRelayEnvelope.TYPE_JOIN,
            GSON.toJson(new JoinPayload("Dan", pass("game", "Eve", false), 1))));
    prove(session, "game", playerKeys);

    assertThat(host.welcome().host()).isTrue();
    assertThat(session.welcome().host()).isFalse();
    assertThat(session.welcome().members())
        .extracting(MemberInfo::name)
        .containsExactly("Dan", "Eve");
    assertThat(router.memberCount("other-game")).isZero();
  }

  @Test
  @DisplayName("A ban by the lobby ends the client's games, and keeps it out of all games")
  void lobbyBan() {
    final FakeSession host = joinAsHost("10.0.0.1", "game", "host");
    final FakeSession banned = joinAsGuest("10.0.0.2", "game", "banned");
    final FakeSession bannedHost = joinAsHost("10.0.0.2", "other-game", "banned host");
    final FakeSession guest = joinAsGuest("10.0.0.3", "other-game", "guest of the banned host");

    router.banFromAllGames(banned.getRemoteAddress());

    awaitClosed(banned, "You have been banned");
    awaitClosed(bannedHost, "You have been banned");
    awaitClosed(guest, "The host left the game");
    assertThat(host.isOpen()).isTrue();
    awaitClosed(joinAsHost("10.0.0.2", "third-game", "again"), "You have been banned");
    assertThat(router.gameCount()).isEqualTo(1);
  }

  @Test
  @DisplayName("Every member gets the passes of the others as the lobby signed them")
  void membersSeeEachOthersPasses() {
    final String hostPass = pass("game", "host", true);
    final String guestPass = pass("game", "guest", false);

    final FakeSession host = join("10.0.0.1", "game", hostPass);
    final FakeSession guest = join("10.0.0.2", "game", guestPass);

    assertThat(guest.welcome().members())
        .extracting(MemberInfo::pass)
        .containsExactly(hostPass, guestPass);
    final String joined = host.payloads(GameRelayEnvelope.TYPE_MEMBER_JOINED).get(0);
    assertThat(GSON.fromJson(joined, MemberInfo.class).pass()).isEqualTo(guestPass);
  }

  @Test
  @DisplayName("A connection is admitted when the player has joined, not when it shows a pass")
  void admittedOnlyAfterProof() {
    final FakeSession session = new FakeSession("10.0.0.1");

    session.says(router, joinMessage(pass("game", "host", true)));
    assertThat(session.admitted).isFalse();
    assertThat(router.memberCount("game")).isZero();

    prove(session, "game", playerKeys);
    assertThat(session.admitted).isTrue();
    assertThat(router.memberCount("game")).isEqualTo(1);
  }

  @Test
  @DisplayName("A pass is useless without the player's private key")
  void copiedPassIsRefused() {
    final FakeSession thief = new FakeSession("10.0.0.1");

    thief.says(router, joinMessage(pass("game", "host", true)));
    prove(thief, "game", Ed25519.generateKeyPair());

    awaitClosed(thief, "This pass belongs to another player");
    assertThat(router.memberCount("game")).isZero();
  }

  @Test
  @DisplayName("The proof from one connection does not work on another")
  void proofCannotBeReplayed() {
    final String pass = pass("game", "host", true);
    final FakeSession player = new FakeSession("10.0.0.1");
    player.says(router, joinMessage(pass));
    final GameRelayEnvelope proof = proofMessage(player, "game", playerKeys);
    final FakeSession thief = new FakeSession("10.0.0.2");
    thief.says(router, joinMessage(pass));

    thief.says(router, proof);

    awaitClosed(thief, "This pass belongs to another player");
    assertThat(router.memberCount("game")).isZero();
  }

  @Test
  @DisplayName("A proof without a challenge, or that cannot be read, lets nobody in")
  void uselessProof() {
    final FakeSession unasked = new FakeSession("10.0.0.1");
    unasked.says(router, message(GameRelayEnvelope.TYPE_PROOF, new ProofPayload("AAAA")));
    final FakeSession empty = new FakeSession("10.0.0.1");
    empty.says(router, joinMessage(pass("game", "host", true)));
    empty.says(router, message(GameRelayEnvelope.TYPE_PROOF, new ProofPayload(null)));

    awaitClosed(empty, "This pass belongs to another player");
    assertThat(router.memberCount("game")).isZero();
  }

  @Test
  @DisplayName("A proof handled after its connection closed does not leave a member behind")
  void proofFromClosedSessionIsIgnored() {
    final FakeSession session = new FakeSession("10.0.0.1");
    session.says(router, joinMessage(pass("game", "host", true)));

    session.open = false;
    prove(session, "game", playerKeys);

    assertThat(router.memberCount("game")).isZero();
  }

  @Test
  @DisplayName("Without a pass, or with an expired or foreign one, a client is refused")
  void invalidPassIsRefused() {
    final KeyPair otherKeys = Ed25519.generateKeyPair();
    final long now = Instant.now().getEpochSecond();
    final String playerKey = Ed25519.toText(playerKeys.getPublic());
    final FakeSession noPass = new FakeSession("10.0.0.1");
    final FakeSession expired = new FakeSession("10.0.0.1");
    final FakeSession foreign = new FakeSession("10.0.0.1");

    noPass.says(router, message(GameRelayEnvelope.TYPE_JOIN, new JoinPayload("host", null, 1)));
    expired.says(
        router,
        joinMessage(
            lobby.sign(new JoinPass("game", "host", true, playerKey, now - 100, now - 10))));
    foreign.says(
        router,
        joinMessage(
            new JoinPassSigner(otherKeys.getPrivate(), otherKeys.getPublic())
                .sign(new JoinPass("game", "host", true, playerKey, now, now + 100))));

    awaitClosed(noPass, NO_PASS);
    awaitClosed(expired, NO_PASS);
    awaitClosed(foreign, NO_PASS);
  }

  @Test
  @DisplayName("A player who arrives before the host is told so, and does not become host")
  void playerBeforeHostIsRefused() {
    final FakeSession early = joinAsGuest("10.0.0.2", "game", "early");

    awaitClosed(early, "The host has not joined this game yet. Try again in a moment.");
    assertThat(joinAsHost("10.0.0.1", "game", "host").welcome().host()).isTrue();
  }

  @Test
  @DisplayName("A player can rejoin with the same pass, which replaces the lost connection")
  void rejoinReplacesOldConnection() {
    joinAsHost("10.0.0.1", "game", "host");
    final String pass = pass("game", "guest", false);
    final FakeSession lost = join("10.0.0.2", "game", pass);

    final FakeSession back = join("10.0.0.3", "game", pass);

    awaitClosed(lost, REPLACED);
    assertThat(back.welcome().members())
        .extracting(MemberInfo::name)
        .containsExactly("host", "guest");
    router.onDisconnect(lost);
    assertThat(router.memberCount("game")).isEqualTo(2);
  }

  @Test
  @DisplayName("A host who rejoins starts the game anew")
  void hostRejoins() {
    final FakeSession lost = joinAsHost("10.0.0.1", "game", "host");
    final FakeSession guest = joinAsGuest("10.0.0.2", "game", "guest");

    final FakeSession back = joinAsHost("10.0.0.1", "game", "host");

    awaitClosed(lost, REPLACED);
    awaitClosed(guest, "The host left the game");
    assertThat(back.welcome().host()).isTrue();
    assertThat(router.memberCount("game")).isEqualTo(1);
  }

  @Test
  @DisplayName("A guest with the host's name is refused and does not replace the host")
  void guestCannotReplaceHost() {
    final FakeSession host = joinAsHost("10.0.0.1", "game", "Dan");

    final FakeSession guest = joinAsGuest("10.0.0.2", "game", "Dan");

    awaitClosed(guest, "The host of this game has the same name");
    assertThat(host.isOpen()).isTrue();
  }

  /** Anybody can log in to the lobby under a name that has no account. */
  @Test
  @DisplayName("Somebody else with the name of a member is refused and does not replace the member")
  void sameNameWithAnotherKey() {
    final FakeSession host = joinAsHost("10.0.0.1", "game", "host");
    final FakeSession guest = joinAsGuest("10.0.0.2", "game", "guest");

    final FakeSession otherGuest =
        join("10.0.0.3", "game", "guest", false, Ed25519.generateKeyPair());
    final FakeSession otherHost = join("10.0.0.3", "game", "host", true, Ed25519.generateKeyPair());

    awaitClosed(
        otherGuest,
        "Another player in this game has your name. If that is you on another computer, leave there"
            + " first.");
    awaitClosed(otherHost, "This game has a host already");
    assertThat(guest.isOpen()).isTrue();
    assertThat(host.isOpen()).isTrue();
    assertThat(router.memberCount("game")).isEqualTo(2);
  }

  /** Two clients on one computer share the key. */
  @Test
  @DisplayName("The same key under another name is another member")
  void sameKeyWithAnotherName() {
    final FakeSession host = joinAsHost("10.0.0.1", "game", "host");
    final FakeSession ann = joinAsGuest("10.0.0.1", "game", "ann");
    final FakeSession bob = joinAsGuest("10.0.0.1", "game", "bob");

    assertThat(bob.welcome().members())
        .extracting(MemberInfo::name)
        .containsExactly("host", "ann", "bob");
    assertThat(host.isOpen() && ann.isOpen()).isTrue();
  }

  @Test
  @DisplayName("One player can be in five games, and still rejoin them")
  void gamesPerPlayer() {
    IntStream.range(0, 5).forEach(i -> joinAsHost("10.0.0." + i, "game " + i, "host"));

    final FakeSession sixth = joinAsHost("10.0.0.6", "game 6", "host");
    final FakeSession again = joinAsHost("10.0.0.7", "game 1", "host");
    final FakeSession somebodyElse =
        join("10.0.0.8", "game 8", "host", true, Ed25519.generateKeyPair());

    awaitClosed(sixth, "You are in too many games on this server");
    assertThat(again.welcome().host()).isTrue();
    assertThat(somebodyElse.welcome().host()).isTrue();
  }

  @Test
  @DisplayName("All addresses in an IPv6 /64 count as one")
  void membersPerNetwork() {
    joinAsHost("10.0.0.1", "game", "host");
    IntStream.range(0, 8).forEach(i -> joinAsGuest("2001:db8::" + i, "game", "guest " + i));

    final FakeSession tooMany = joinAsGuest("2001:db8::ffff:1", "game", "guest 8");
    final FakeSession neighbour = joinAsGuest("2001:db8:0:1::1", "game", "neighbour");

    awaitClosed(tooMany, "Too many players in this game share your address");
    assertThat(neighbour.isOpen()).isTrue();
  }

  @Test
  @DisplayName("A guest who floods a host that does not keep up is disconnected, not the host")
  void floodFromGuest() {
    final FakeSession host = joinAsHost("10.0.0.1", "game", "host");
    final FakeSession guest = joinAsGuest("10.0.0.2", "game", "guest");
    final GameRelayEnvelope megabyte = gameMessage(host.nodeId(), "x".repeat(1024 * 1024));

    IntStream.range(0, 10).forEach(i -> guest.says(router, megabyte));
    assertThat(guest.isOpen()).as("The host keeps up").isTrue();
    host.reads = false;
    IntStream.range(0, 10).forEach(i -> guest.says(router, megabyte));

    awaitClosed(guest, "You sent more than the others can receive");
    assertThat(host.payloads(GameRelayEnvelope.TYPE_GAME)).hasSize(10 + 3);
    assertThat(host.isOpen()).isTrue();
  }

  @Test
  @DisplayName("Joining again, under any name, does not let a guest send more")
  void floodFromGuestWhoRejoins() {
    final FakeSession host = joinAsHost("10.0.0.1", "game", "host");
    host.reads = false;
    final GameRelayEnvelope megabyte = gameMessage(host.nodeId(), "x".repeat(1024 * 1024));
    final FakeSession guest = joinAsGuest("10.0.0.2", "game", "guest");
    IntStream.range(0, 3).forEach(i -> guest.says(router, megabyte));
    router.onDisconnect(guest);

    final FakeSession sameGuest = joinAsGuest("10.0.0.2", "game", "another name");
    sameGuest.says(router, megabyte);

    awaitClosed(sameGuest, "You sent more than the others can receive");
    assertThat(host.payloads(GameRelayEnvelope.TYPE_GAME)).hasSize(3);
    final FakeSession otherGuest = joinAsGuest("10.0.0.3", "game", "other");
    otherGuest.says(router, megabyte);
    assertThat(otherGuest.isOpen()).isTrue();
  }

  @Test
  @DisplayName("A guest whose message was refused can send again after rejoining")
  void refusedMessageDoesNotCount() {
    final FakeSession host = joinAsHost("10.0.0.1", "game", "host");
    final FakeSession guest = joinAsGuest("10.0.0.2", "game", "guest");
    guest.says(router, gameMessage(host.nodeId(), "x".repeat(5 * 1024 * 1024)));
    awaitClosed(guest, "You sent more than the others can receive");

    final FakeSession back = joinAsGuest("10.0.0.2", "game", "guest");
    back.says(router, gameMessage(host.nodeId(), "hello"));

    assertThat(back.isOpen()).isTrue();
    assertThat(host.payloads(GameRelayEnvelope.TYPE_GAME)).containsExactly("hello");
  }

  /** The connection to the guest has a limit of its own, which is larger. */
  @Test
  @DisplayName("A host can have more waiting for a guest, eg: a saved game")
  void largeMessagesFromHost() {
    final FakeSession host = joinAsHost("10.0.0.1", "game", "host");
    final FakeSession guest = joinAsGuest("10.0.0.2", "game", "guest");
    guest.reads = false;

    host.says(router, gameMessage(guest.nodeId(), "x".repeat(11 * 1024 * 1024)));
    host.says(router, gameMessage(guest.nodeId(), "x".repeat(11 * 1024 * 1024)));

    assertThat(guest.payloads(GameRelayEnvelope.TYPE_GAME)).hasSize(2);
    assertThat(host.isOpen()).isTrue();
  }

  /** Checking takes long enough for a stream of strangers to hold up all games. */
  @Test
  @DisplayName("Passes and proofs are checked without holding up other games")
  void checksWithoutLock() {
    final List<Boolean> lockedWhileChecking = new ArrayList<>();
    final GameRelayRouter[] lockedRouter = new GameRelayRouter[1];
    lockedRouter[0] =
        new GameRelayRouter(
            new JoinPassVerifier(List.of(lobbyKeys.getPublic())) {
              @Override
              public Optional<JoinPass> verifyForJoining(final String pass, final Instant now) {
                lockedWhileChecking.add(Thread.holdsLock(lockedRouter[0]));
                return super.verifyForJoining(pass, now);
              }
            },
            (pass, challenge, signature) -> {
              lockedWhileChecking.add(Thread.holdsLock(lockedRouter[0]));
              return true;
            });
    final FakeSession host = new FakeSession("10.0.0.1");

    host.says(lockedRouter[0], joinMessage(pass("game", "host", true)));
    host.says(lockedRouter[0], proofMessage(host, "game", playerKeys));

    assertThat(host.welcome().host()).isTrue();
    assertThat(lockedWhileChecking).containsExactly(false, false);
  }

  /**
   * Closing takes the connection's lock. A connection that closes by itself holds that while it
   * tells the router, so with the router's lock held, both would wait forever.
   */
  @Test
  @DisplayName("Connections are closed without the router's lock")
  void closesWithoutLock() {
    final FakeSession host = joinAsHost("10.0.0.1", "game", "host");
    final FakeSession guest = joinAsGuest("10.0.0.2", "game", "guest");
    final FakeSession refused = new FakeSession("10.0.0.3");
    final List<Boolean> lockedWhileClosing = new CopyOnWriteArrayList<>();
    for (final FakeSession session : List.of(host, guest, refused)) {
      session.onClose = () -> lockedWhileClosing.add(Thread.holdsLock(router));
    }

    refused.says(router, joinMessage(pass("other-game", "guest", false)));
    prove(refused, "other-game", playerKeys);
    joinAsHost("10.0.0.1", "game", "host");

    await().until(() -> lockedWhileClosing.size() == 3);
    assertThat(lockedWhileClosing).containsOnly(false);
  }

  @Test
  @DisplayName("One address can fill 8 places in a game, and a rejoining player needs no other")
  void membersPerAddress() {
    joinAsHost("10.0.0.1", "game", "host");
    IntStream.range(0, 8).forEach(i -> joinAsGuest("10.0.0.2", "game", "guest " + i));

    final FakeSession tooMany = joinAsGuest("10.0.0.2", "game", "guest 8");
    joinAsGuest("10.0.0.2", "game", "guest 3");
    joinAsGuest("10.0.0.3", "game", "guest from elsewhere");
    joinAsHost("10.0.0.2", "other-game", "host");

    awaitClosed(tooMany, "Too many players in this game share your address");
    assertThat(router.memberCount("game")).isEqualTo(10);
    assertThat(router.memberCount("other-game")).isEqualTo(1);
  }

  @Test
  @DisplayName("A host who banned a player at the host's own address can still rejoin")
  void banDoesNotLockOutTheHost() {
    final FakeSession host = joinAsHost("10.0.0.1", "game", "host");
    final FakeSession guest = joinAsGuest("10.0.0.1", "game", "guest");
    host.says(router, message(GameRelayEnvelope.TYPE_BOOT, new BootPayload(guest.nodeId(), true)));

    final FakeSession hostAgain = joinAsHost("10.0.0.1", "game", "host");
    final FakeSession guestAgain = joinAsGuest("10.0.0.1", "game", "guest");

    assertThat(hostAgain.welcome().host()).isTrue();
    awaitClosed(guestAgain, "You have been banned");
  }

  @Test
  @DisplayName("A draining relay refuses new games")
  void drainingRefusesNewGames() {
    router.startDraining();

    final FakeSession host = joinAsHost("10.0.0.1", "game", "host");
    final FakeSession guest = joinAsGuest("10.0.0.2", "game", "guest");

    awaitClosed(host, DRAINING);
    awaitClosed(guest, DRAINING);
    assertThat(router.gameCount()).isZero();
  }

  /** The host's relay pass was accepted before the drain, but nobody has joined the game yet. */
  @Test
  @DisplayName("A host who was only challenged when the drain began is refused")
  void drainingRefusesHostHalfWay() {
    final FakeSession host = new FakeSession("10.0.0.1");
    host.says(router, joinMessage(pass("game", "host", true)));

    router.startDraining();
    prove(host, "game", playerKeys);

    awaitClosed(host, DRAINING);
    assertThat(router.gameCount()).isZero();
  }

  @Test
  @DisplayName("While a relay drains, players can join and rejoin the games that it carries")
  void drainingKeepsCurrentGames() {
    joinAsHost("10.0.0.1", "game", "host");
    final FakeSession lost = joinAsGuest("10.0.0.2", "game", "guest");

    router.startDraining();
    final FakeSession back = joinAsGuest("10.0.0.2", "game", "guest");
    final FakeSession newcomer = joinAsGuest("10.0.0.3", "game", "newcomer");

    awaitClosed(lost, REPLACED);
    assertThat(back.isOpen()).isTrue();
    assertThat(newcomer.isOpen()).isTrue();
    assertThat(router.memberCount("game")).isEqualTo(3);
  }

  @Test
  @DisplayName("While a relay drains, a host is let back until the relay has noticed the loss")
  void drainingAndTheHostRejoins() {
    joinAsHost("10.0.0.1", "game", "host");
    router.startDraining();

    final FakeSession back = joinAsHost("10.0.0.1", "game", "host");
    assertThat(back.welcome().host()).isTrue();
    assertThat(router.gameCount()).isEqualTo(1);

    router.onDisconnect(back);
    assertThat(router.gameCount()).isZero();
    awaitClosed(joinAsHost("10.0.0.1", "game", "host"), DRAINING);
  }

  private FakeSession joinAsHost(final String address, final String gameId, final String name) {
    return join(address, gameId, pass(gameId, name, true));
  }

  private FakeSession joinAsGuest(final String address, final String gameId, final String name) {
    return join(address, gameId, pass(gameId, name, false));
  }

  private FakeSession join(final String address, final String gameId, final String signedPass) {
    final FakeSession session = new FakeSession(address);
    session.says(router, joinMessage(signedPass));
    prove(session, gameId, playerKeys);
    return session;
  }

  private FakeSession join(
      final String address,
      final String gameId,
      final String name,
      final boolean host,
      final KeyPair keys) {
    final FakeSession session = new FakeSession(address);
    session.says(router, joinMessage(pass(gameId, name, host, keys)));
    prove(session, gameId, keys);
    return session;
  }

  private String pass(final String gameId, final String name, final boolean host) {
    return pass(gameId, name, host, playerKeys);
  }

  private String pass(
      final String gameId, final String name, final boolean host, final KeyPair keys) {
    final long now = Instant.now().getEpochSecond();
    return lobby.sign(
        new JoinPass(gameId, name, host, Ed25519.toText(keys.getPublic()), now, now + 1000));
  }

  private static GameRelayEnvelope gameMessage(final String to, final String payload) {
    return new GameRelayEnvelope(null, to, null, GameRelayEnvelope.TYPE_GAME, payload);
  }

  private void prove(final FakeSession session, final String gameId, final KeyPair keys) {
    session.says(router, proofMessage(session, gameId, keys));
  }

  private static GameRelayEnvelope proofMessage(
      final FakeSession session, final String gameId, final KeyPair keys) {
    final String challenge =
        GSON.fromJson(
                session.payloads(GameRelayEnvelope.TYPE_CHALLENGE).get(0), ChallengePayload.class)
            .challenge();
    return message(
        GameRelayEnvelope.TYPE_PROOF,
        new ProofPayload(JoinProof.sign(keys.getPrivate(), gameId, challenge)));
  }

  private static GameRelayEnvelope joinMessage(final String signedPass) {
    return message(GameRelayEnvelope.TYPE_JOIN, new JoinPayload(null, signedPass, 1));
  }

  private static GameRelayEnvelope message(final String type, final Object payload) {
    return new GameRelayEnvelope(null, null, null, type, GSON.toJson(payload));
  }

  private static void awaitClosed(final FakeSession session, final String reason) {
    await().until(() -> reason.equals(session.closeReason));
  }
}
