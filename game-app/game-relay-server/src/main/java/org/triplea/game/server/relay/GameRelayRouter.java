package org.triplea.game.server.relay;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Strings;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import java.net.InetAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import javax.websocket.CloseReason;
import lombok.Getter;
import org.triplea.game.server.relay.RelayControl.BootPayload;
import org.triplea.game.server.relay.RelayControl.ChallengePayload;
import org.triplea.game.server.relay.RelayControl.JoinPayload;
import org.triplea.game.server.relay.RelayControl.MemberInfo;
import org.triplea.game.server.relay.RelayControl.MemberLeftPayload;
import org.triplea.game.server.relay.RelayControl.ProofPayload;
import org.triplea.game.server.relay.RelayControl.WelcomePayload;
import org.triplea.http.client.lobby.game.relay.JoinPass;
import org.triplea.http.client.lobby.game.relay.JoinPassVerifier;
import org.triplea.web.socket.ClientNetwork;
import org.triplea.web.socket.LimitedLog;
import org.triplea.web.socket.OutgoingMessage;
import org.triplea.web.socket.WebSocketSession;

/**
 * Multiplexes many games onto one relay and routes {@link GameRelayEnvelope}s within a single game.
 *
 * <ul>
 *   <li>A game message without a {@code to} is delivered to all other members of its game.
 *   <li>A game message with a {@code to} nodeId is delivered only to that member of the same game.
 *   <li>A game's host may boot and ban. The game ends when the host leaves: remaining members are
 *       disconnected.
 * </ul>
 *
 * <p>A relay that many games share has a {@link JoinPassVerifier} and takes game, name and host
 * from the lobby's {@link JoinPass}. Without one, clients state game and name themselves, and the
 * first to join a game is its host.
 *
 * <p>Clients are untrusted: anything they send may be malformed or forged. Use {@link LimitedLog}
 * for whatever a client can cause.
 *
 * <p>One lock guards all games. Sends only queue the message, so they are safe to make while
 * holding it, and doing so gives every member the same order of joins, leaves and messages.
 * Signatures are checked, and game messages written, without it: that is slow enough for one client
 * to hold up every game.
 */
public class GameRelayRouter {
  private static final Gson GSON = new Gson();

  /** Writes {@code <} and the like as they are, for which Gson uses six characters by default. */
  private static final Gson COMPACT_GSON = new GsonBuilder().disableHtmlEscaping().create();

  private static final int MAX_NAME_LENGTH = 50;
  private static final String BANNED = "You have been banned";
  private static final String OLDER_THAN_HOST =
      "This game is hosted with a newer version of TripleA. Update TripleA to join it.";
  private static final String DRAINING =
      "This server is about to restart and takes no new games. Start again from the lobby.";

  /**
   * Players who share a household or a network may play together, but one client cannot fill a
   * game. Applies only with passes: any number may play a direct or LAN game from one address.
   */
  private static final int MAX_MEMBERS_PER_CLIENT = 8;

  /**
   * Games that a player can be in at one time, on a relay with passes. The lobby lets a player host
   * three.
   */
  private static final int MAX_GAMES_PER_PLAYER = 5;

  /**
   * What can wait for others from the guests at one address, on a relay with passes. Guests send
   * moves and chat, which are far smaller. More would let a guest keep the host from receiving
   * anything else, and finally have the host disconnected for being too far behind.
   */
  private static final long MAX_WAITING_BYTES_FROM_GUEST = 4 * 1024 * 1024;

  /** Twice as long as a pass works. After that, the lobby keeps a banned player out by itself. */
  private static final Duration LOBBY_BAN_DURATION = Duration.ofMinutes(10);

  /** Room for what the relay adds to a message: the game's ID, and the sender's. */
  private static final int MAX_ADDED_LENGTH = 1024;

  /** Without passes, clients make up the game's ID, which is then sent with each message. */
  private static final int MAX_GAME_ID_LENGTH = 100;

  /** Whether only the games that exist may go on. */
  @Getter private volatile boolean draining = false;

  private final LimitedLog clientLog = new LimitedLog(GameRelayRouter.class);

  /** Null if anyone may join any game. */
  @Nullable private final JoinPassVerifier passVerifier;

  private final ProofCheck proofCheck;

  /**
   * Lasts until the relay stops, because a host who lost the connection can host the game again.
   */
  private final Set<GameClient> bans = new HashSet<>();

  /**
   * Size of the messages from the guests at each address that others have not received yet. It is
   * kept for as long as the game lasts, because the messages still wait if a guest leaves.
   */
  private final Map<GameClient, AtomicLong> guestsWaitingBytes = new HashMap<>();

  /**
   * Clients that the lobby has banned, by {@link ClientNetwork}. They are kept for a while only,
   * because the lobby does not tell when a ban is over.
   */
  private final Cache<InetAddress, Boolean> lobbyBans =
      Caffeine.newBuilder().expireAfterWrite(LOBBY_BAN_DURATION).build();

  /** Game id to its members by nodeId, in join order. */
  private final Map<String, Map<String, Member>> games = new HashMap<>();

  private final Map<String, Member> membersBySessionId = new HashMap<>();

  /** Players with a pass who have not proven yet that it is theirs, by session id. */
  private final Map<String, PendingJoin> pendingJoins = new HashMap<>();

  private record GameClient(String gameId, InetAddress network) {
    static GameClient of(final String gameId, final InetAddress address) {
      return new GameClient(gameId, ClientNetwork.of(address));
    }
  }

  /**
   * A connected, joined participant of a game.
   *
   * @param signedPass Null on a relay without passes, as is the key.
   * @param playerKey What a player is known by; anyone can use the same name in the lobby.
   * @param waitingBytes Size of the messages from this member that others have not received yet.
   *     Guests at one address share the count, see {@link #guestsWaitingBytes}.
   */
  private record Member(
      String nodeId,
      String name,
      int messagesVersion,
      String gameId,
      WebSocketSession session,
      boolean host,
      @Nullable String signedPass,
      @Nullable String playerKey,
      AtomicLong waitingBytes) {

    boolean isFrom(final InetAddress address) {
      return ClientNetwork.of(address).equals(ClientNetwork.of(session.getRemoteAddress()));
    }

    boolean isNamed(final JoinPass pass) {
      return name.equals(pass.playerName());
    }

    boolean hasKeyOf(final JoinPass pass) {
      return pass.playerPublicKey().equals(playerKey);
    }

    MemberInfo info() {
      return new MemberInfo(nodeId, name, signedPass);
    }

    boolean isLimitedGuest() {
      return !host && signedPass != null;
    }
  }

  /** Whether the signature shows that the sender owns the pass; see {@link JoinProof}. */
  interface ProofCheck {
    boolean isValid(JoinPass pass, String challenge, String signature);
  }

  private record PendingJoin(
      JoinPass pass, String signedPass, int messagesVersion, String challenge) {}

  /** Creates a router for a relay that anyone may join, eg: in the process of a game's host. */
  public GameRelayRouter() {
    this(null);
  }

  /** Creates a router that admits only players with a pass, unless the verifier is null. */
  public GameRelayRouter(@Nullable final JoinPassVerifier passVerifier) {
    this(passVerifier, JoinProof::isValid);
  }

  @VisibleForTesting
  GameRelayRouter(@Nullable final JoinPassVerifier passVerifier, final ProofCheck proofCheck) {
    this.passVerifier = passVerifier;
    this.proofCheck = proofCheck;
  }

  /**
   * @param receivedLength How many characters the client sent for this message.
   */
  public void handleMessage(
      final WebSocketSession session,
      @Nullable final GameRelayEnvelope envelope,
      final int receivedLength) {
    if (envelope == null || envelope.type() == null) {
      clientLog.info("Ignoring relay message without a type");
      return;
    }
    switch (envelope.type()) {
      case GameRelayEnvelope.TYPE_JOIN -> handleJoin(session, envelope);
      case GameRelayEnvelope.TYPE_PROOF -> handleProof(session, envelope);
      case GameRelayEnvelope.TYPE_BOOT -> handleBoot(session, envelope);
      case GameRelayEnvelope.TYPE_GAME -> handleGameMessage(session, envelope, receivedLength);
      // The remaining types are sent by the relay only; forwarding one would let a client forge it.
      default -> clientLog.info("Ignoring relay message of unexpected type: {}", envelope.type());
    }
  }

  private void handleJoin(final WebSocketSession session, final GameRelayEnvelope envelope) {
    final JoinPayload join =
        parse(envelope.payload(), JoinPayload.class).orElse(new JoinPayload(null, null, 0));
    if (passVerifier == null) {
      joinWithoutPass(session, envelope.gameId(), join);
    } else {
      challenge(session, join, passVerifier);
    }
  }

  private synchronized boolean canJoin(final WebSocketSession session) {
    if (membersBySessionId.containsKey(session.getId())
        || pendingJoins.containsKey(session.getId())) {
      clientLog.info("Ignoring JOIN from a session that already sent one");
      return false;
    }
    // A JOIN can be processed after its session's disconnect; nothing would ever remove the member.
    return session.isOpen();
  }

  private synchronized void joinWithoutPass(
      final WebSocketSession session, @Nullable final String gameId, final JoinPayload join) {
    if (!canJoin(session)) {
      return;
    }
    final String requestedName = join.playerName();
    if (gameId == null
        || gameId.length() > MAX_GAME_ID_LENGTH
        || Strings.nullToEmpty(requestedName).isBlank()) {
      clientLog.info("Ignoring JOIN without a usable game id or player name");
      return;
    }
    if (isBanned(session.getRemoteAddress(), gameId)) {
      refuse(session, BANNED);
      return;
    }
    final Map<String, Member> members = games.getOrDefault(gameId, Map.of());
    if (draining && members.isEmpty()) {
      refuse(session, DRAINING);
      return;
    }
    if (isOlderThanHost(join.messagesVersion(), members.values())) {
      refuse(session, OLDER_THAN_HOST);
      return;
    }
    addMember(
        new Member(
            UUID.randomUUID().toString(),
            uniqueName(requestedName, members),
            join.messagesVersion(),
            gameId,
            session,
            members.isEmpty(),
            null,
            null,
            new AtomicLong()));
  }

  private void challenge(
      final WebSocketSession session, final JoinPayload join, final JoinPassVerifier verifier) {
    if (!canJoin(session)) {
      return;
    }
    final String signedPass = Strings.nullToEmpty(join.pass());
    final JoinPass pass = verifier.verifyForJoining(signedPass, Instant.now()).orElse(null);
    if (pass == null) {
      refuse(session, "No valid pass for this game. Join it again from the lobby.");
      return;
    }
    final String challenge = JoinProof.newChallenge();
    synchronized (this) {
      if (!canJoin(session)) {
        return;
      }
      pendingJoins.put(
          session.getId(), new PendingJoin(pass, signedPass, join.messagesVersion(), challenge));
    }
    send(
        session,
        new GameRelayEnvelope(
            pass.gameId(),
            null,
            null,
            GameRelayEnvelope.TYPE_CHALLENGE,
            GSON.toJson(new ChallengePayload(challenge))));
  }

  private void handleProof(final WebSocketSession session, final GameRelayEnvelope envelope) {
    final PendingJoin join = removePendingJoin(session);
    if (join == null) {
      clientLog.info("Ignoring PROOF from a session that was not challenged");
      return;
    }
    final String signature =
        parse(envelope.payload(), ProofPayload.class).map(ProofPayload::signature).orElse("");
    if (proofCheck.isValid(join.pass, join.challenge, signature)) {
      joinWithPass(session, join);
    } else {
      refuse(session, "This pass belongs to another player");
    }
  }

  private synchronized @Nullable PendingJoin removePendingJoin(final WebSocketSession session) {
    return pendingJoins.remove(session.getId());
  }

  private synchronized void joinWithPass(final WebSocketSession session, final PendingJoin join) {
    if (!canJoin(session)) {
      return;
    }
    final JoinPass pass = join.pass;
    final InetAddress address = session.getRemoteAddress();
    // A host may have banned a player who shares the host's address.
    if (lobbyBans.getIfPresent(ClientNetwork.of(address)) != null
        || (!pass.host() && isBanned(address, pass.gameId()))) {
      refuse(session, BANNED);
      return;
    }
    final Collection<Member> members = games.getOrDefault(pass.gameId(), Map.of()).values();
    if (draining && members.isEmpty()) {
      refuse(session, DRAINING);
      return;
    }
    if (countOtherGames(pass, membersBySessionId.values()) >= MAX_GAMES_PER_PLAYER) {
      refuse(session, "You are in too many games on this server");
      return;
    }
    final Optional<String> refusal = reasonToRefuse(join, address, members);
    if (refusal.isPresent()) {
      refuse(session, refusal.get());
      return;
    }
    // A player who lost the connection can be back before the relay notices the loss. If it is the
    // host, this ends the game, as the loss would have, and the host can start it anew.
    members.stream()
        .filter(member -> isReplacedBy(member, pass))
        .findAny()
        .ifPresent(member -> disconnect(member, "You joined again from another connection"));
    addMember(
        new Member(
            UUID.randomUUID().toString(),
            pass.playerName(),
            join.messagesVersion,
            pass.gameId(),
            session,
            pass.host(),
            join.signedPass,
            pass.playerPublicKey(),
            pass.host()
                ? new AtomicLong()
                : guestsWaitingBytes.computeIfAbsent(
                    GameClient.of(pass.gameId(), address), key -> new AtomicLong())));
  }

  /** Whether the owner of the pass is this member. A name alone does not tell. */
  private static boolean isReplacedBy(final Member member, final JoinPass pass) {
    return member.hasKeyOf(pass) && member.host == pass.host() && member.isNamed(pass);
  }

  private static long countOtherGames(final JoinPass pass, final Collection<Member> allMembers) {
    return allMembers.stream()
        .filter(member -> member.hasKeyOf(pass))
        .map(Member::gameId)
        .filter(gameId -> !gameId.equals(pass.gameId()))
        .distinct()
        .count();
  }

  /** Returns what to tell a player whom the game's members leave no place for. */
  private static Optional<String> reasonToRefuse(
      final PendingJoin join, final InetAddress address, final Collection<Member> members) {
    final JoinPass pass = join.pass;
    final List<Member> others =
        members.stream().filter(member -> !isReplacedBy(member, pass)).toList();
    if (pass.host()) {
      return others.stream().anyMatch(Member::host)
          ? Optional.of("This game has a host already")
          : Optional.empty();
    }
    if (members.isEmpty()) {
      return Optional.of("The host has not joined this game yet. Try again in a moment.");
    }
    if (isOlderThanHost(join.messagesVersion, members)) {
      return Optional.of(OLDER_THAN_HOST);
    }
    if (others.stream().anyMatch(member -> member.host && member.isNamed(pass))) {
      return Optional.of("The host of this game has the same name");
    }
    if (others.stream().anyMatch(member -> member.isNamed(pass))) {
      return Optional.of(
          "Another player in this game has your name. If that is you on another computer, leave"
              + " there first.");
    }
    return others.stream().filter(member -> member.isFrom(address)).count()
            >= MAX_MEMBERS_PER_CLIENT
        ? Optional.of("Too many players in this game share your address")
        : Optional.empty();
  }

  private static boolean isOlderThanHost(
      final int messagesVersion, final Collection<Member> members) {
    return members.stream()
        .anyMatch(member -> member.host && messagesVersion < member.messagesVersion);
  }

  private boolean isBanned(final InetAddress address, final String gameId) {
    return bans.contains(GameClient.of(gameId, address));
  }

  private void refuse(final WebSocketSession session, final String reason) {
    clientLog.info("Refusing a player: {}", reason);
    close(session, reason);
  }

  private void addMember(final Member member) {
    // Before the reply, because a client that has read it may send large messages.
    member.session.admit();
    final Map<String, Member> members =
        games.computeIfAbsent(member.gameId, key -> new LinkedHashMap<>());
    members.put(member.nodeId, member);
    membersBySessionId.put(member.session.getId(), member);

    final List<MemberInfo> memberInfos = members.values().stream().map(Member::info).toList();
    final int hostsVersion = members.values().iterator().next().messagesVersion;
    send(
        List.of(member),
        control(
            member,
            GameRelayEnvelope.TYPE_WELCOME,
            new WelcomePayload(member.nodeId, member.host, memberInfos, hostsVersion)));
    send(
        othersInGame(member), control(member, GameRelayEnvelope.TYPE_MEMBER_JOINED, member.info()));
  }

  /** Players are told apart by name, so a duplicate would let a client pass as another player. */
  private static String uniqueName(final String requested, final Map<String, Member> members) {
    final Set<String> taken =
        members.values().stream().map(Member::name).collect(Collectors.toSet());
    final String trimmed = requested.trim();
    final String base = trimmed.substring(0, Math.min(trimmed.length(), MAX_NAME_LENGTH));
    String name = base;
    for (int i = 1; taken.contains(name); i++) {
      name = base + " (" + i + ")";
    }
    return name;
  }

  private void handleGameMessage(
      final WebSocketSession session, final GameRelayEnvelope envelope, final int receivedLength) {
    final Member sender = findMember(session).orElse(null);
    if (sender == null) {
      clientLog.info("Ignoring game message from a session that has not joined a game");
      return;
    }
    // 'gameId' and 'from' come from the relay's own records, so a client cannot forge them.
    // Written without our lock, because that takes a while for a large message.
    final String text =
        toJson(
            new GameRelayEnvelope(
                sender.gameId,
                envelope.to(),
                sender.nodeId,
                GameRelayEnvelope.TYPE_GAME,
                envelope.payload(),
                envelope.signature()));
    final OutgoingMessage message = new OutgoingMessage(text);
    synchronized (this) {
      if (!membersBySessionId.containsKey(session.getId())) {
        // Removed in the meantime
        return;
      }
      if (text.length() > receivedLength + MAX_ADDED_LENGTH) {
        // Any JSON library can write a message so that this does not happen.
        disconnect(sender, "Your game sent a message that cannot be passed on");
        return;
      }
      final List<Member> targets =
          envelope.to() == null
              ? othersInGame(sender)
              : Stream.ofNullable(games.get(sender.gameId).get(envelope.to())).toList();
      final long addedBytes = message.size() * targets.size();
      if (sender.waitingBytes.addAndGet(addedBytes) > MAX_WAITING_BYTES_FROM_GUEST
          && sender.isLimitedGuest()) {
        // Nobody receives this message, and the count lives on when the guest rejoins.
        sender.waitingBytes.addAndGet(-addedBytes);
        disconnect(sender, "You sent more than the others can receive");
        return;
      }
      targets.forEach(
          target ->
              target.session.send(message, () -> sender.waitingBytes.addAndGet(-message.size())));
    }
  }

  private synchronized Optional<Member> findMember(final WebSocketSession session) {
    return Optional.ofNullable(membersBySessionId.get(session.getId()));
  }

  private synchronized void handleBoot(
      final WebSocketSession session, final GameRelayEnvelope envelope) {
    final Member requester = membersBySessionId.get(session.getId());
    if (requester == null || !requester.host) {
      clientLog.info("Ignoring BOOT from a session that is not a host");
      return;
    }
    final BootPayload boot = parse(envelope.payload(), BootPayload.class).orElse(null);
    final Member target =
        boot == null ? null : games.get(requester.gameId).get(boot.targetNodeId());
    if (target == null) {
      return;
    }
    if (boot.ban()) {
      bans.add(GameClient.of(requester.gameId, target.session.getRemoteAddress()));
    }
    disconnect(target, boot.ban() ? BANNED : "Removed by host");
  }

  /** Refuses new games from now on. The current ones go on, and their players can rejoin. */
  public synchronized void startDraining() {
    draining = true;
  }

  /**
   * Disconnects a client that the lobby has banned, and refuses it for ten minutes, on a relay with
   * passes. By then, no pass from before the ban works, and the lobby issues no new one.
   */
  public synchronized void banFromAllGames(final InetAddress address) {
    lobbyBans.put(ClientNetwork.of(address), true);
    for (final Member member : List.copyOf(membersBySessionId.values())) {
      // Removing a host removes the other members of its game.
      if (member.isFrom(address) && membersBySessionId.containsKey(member.session.getId())) {
        disconnect(member, BANNED);
      }
    }
  }

  /** Invoked by the messaging bus when a session disconnects; cleans up any membership. */
  public synchronized void onDisconnect(final WebSocketSession session) {
    removePendingJoin(session);
    Optional.ofNullable(membersBySessionId.get(session.getId())).ifPresent(this::removeMember);
  }

  private void disconnect(final Member member, final String reason) {
    removeMember(member);
    close(member.session, reason);
  }

  private void removeMember(final Member member) {
    membersBySessionId.remove(member.session.getId());
    final Map<String, Member> members = games.get(member.gameId);
    members.remove(member.nodeId);
    if (member.host) {
      games.remove(member.gameId);
      guestsWaitingBytes.keySet().removeIf(client -> client.gameId.equals(member.gameId));
      members.values().forEach(m -> membersBySessionId.remove(m.session.getId()));
      members.values().forEach(m -> close(m.session, "The host left the game"));
      return;
    }
    send(
        List.copyOf(members.values()),
        control(member, GameRelayEnvelope.TYPE_MEMBER_LEFT, new MemberLeftPayload(member.nodeId)));
  }

  /**
   * Closes on another thread, because closing takes the connection's lock. A connection that is
   * closing itself holds that lock while it waits for ours in {@link #onDisconnect}.
   */
  private static void close(final WebSocketSession session, final String reason) {
    final CloseReason closeReason = new CloseReason(CloseReason.CloseCodes.NORMAL_CLOSURE, reason);
    Thread.startVirtualThread(() -> session.close(closeReason));
  }

  private List<Member> othersInGame(final Member member) {
    final List<Member> others = new ArrayList<>(games.get(member.gameId).values());
    others.remove(member);
    return others;
  }

  private static GameRelayEnvelope control(
      final Member subject, final String type, final Object payload) {
    return new GameRelayEnvelope(subject.gameId, null, null, type, GSON.toJson(payload));
  }

  /**
   * Sends on the calling thread rather than through the messaging bus, which starts a thread per
   * message and so loses the order that players' game states depend on.
   */
  private static void send(final List<Member> targets, final GameRelayEnvelope envelope) {
    final OutgoingMessage message = new OutgoingMessage(toJson(envelope));
    targets.forEach(target -> target.session.send(message, () -> {}));
  }

  private static void send(final WebSocketSession target, final GameRelayEnvelope envelope) {
    target.sendText(toJson(envelope));
  }

  /** Does the same as {@link GameRelayEnvelope#toEnvelope()} and Gson, but writes less. */
  private static String toJson(final GameRelayEnvelope envelope) {
    return COMPACT_GSON.toJson(
        Map.of(
            "messageTypeId", GameRelayEnvelope.TYPE.getMessageTypeId(),
            "payload", COMPACT_GSON.toJson(envelope)));
  }

  private static <T> Optional<T> parse(@Nullable final String json, final Class<T> type) {
    try {
      return Optional.ofNullable(GSON.fromJson(json, type));
    } catch (final JsonParseException e) {
      return Optional.empty();
    }
  }

  public synchronized int gameCount() {
    return games.size();
  }

  @VisibleForTesting
  public synchronized int memberCount(final String gameId) {
    return games.getOrDefault(gameId, Map.of()).size();
  }
}
