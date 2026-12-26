package org.triplea.game.server.relay;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Strings;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import javax.websocket.CloseReason;
import org.triplea.game.server.relay.RelayControl.BootPayload;
import org.triplea.game.server.relay.RelayControl.JoinPayload;
import org.triplea.game.server.relay.RelayControl.MemberInfo;
import org.triplea.game.server.relay.RelayControl.MemberJoinedPayload;
import org.triplea.game.server.relay.RelayControl.MemberLeftPayload;
import org.triplea.game.server.relay.RelayControl.WelcomePayload;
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
 *   <li>The first client to join a game is its host, which may boot and ban. The game ends when the
 *       host leaves: remaining members are disconnected.
 * </ul>
 *
 * <p>Clients are untrusted: anything they send may be malformed or forged. Use {@link LimitedLog}
 * for whatever a client can cause.
 *
 * <p>One lock guards all games. Sends only queue the message, so they are safe to make while
 * holding it, and doing so gives every member the same order of joins, leaves and messages. Game
 * messages are written without it: that is slow enough for one client to hold up every game.
 */
public class GameRelayRouter {
  private static final Gson GSON = new Gson();

  /** Writes {@code <} and the like as they are, for which Gson uses six characters by default. */
  private static final Gson COMPACT_GSON = new GsonBuilder().disableHtmlEscaping().create();

  private static final int MAX_NAME_LENGTH = 50;
  private static final String BANNED = "You have been banned";

  /** Room for what the relay adds to a message: the game's ID, and the sender's. */
  private static final int MAX_ADDED_LENGTH = 1024;

  /** Clients make up the game's ID, which is then sent with each message. */
  private static final int MAX_GAME_ID_LENGTH = 100;

  private final LimitedLog clientLog = new LimitedLog(GameRelayRouter.class);

  /** Game id to its members by nodeId, in join order. */
  private final Map<String, Map<String, Member>> games = new HashMap<>();

  private final Map<String, Member> membersBySessionId = new HashMap<>();

  /**
   * Lasts until the relay stops, because a host who lost the connection can host the game again.
   */
  private final Set<GameBan> bans = new HashSet<>();

  private record GameBan(String gameId, InetAddress client) {}

  /** A connected, joined participant of a game. */
  private record Member(
      String nodeId, String name, String gameId, WebSocketSession session, boolean host) {}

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
      case GameRelayEnvelope.TYPE_BOOT -> handleBoot(session, envelope);
      case GameRelayEnvelope.TYPE_GAME -> handleGameMessage(session, envelope, receivedLength);
      // The remaining types are sent by the relay only; forwarding one would let a client forge it.
      default -> clientLog.info("Ignoring relay message of unexpected type: {}", envelope.type());
    }
  }

  private synchronized void handleJoin(
      final WebSocketSession session, final GameRelayEnvelope envelope) {
    final String gameId = envelope.gameId();
    final String requestedName =
        parse(envelope.payload(), JoinPayload.class).map(JoinPayload::playerName).orElse(null);
    if (gameId == null
        || gameId.length() > MAX_GAME_ID_LENGTH
        || Strings.nullToEmpty(requestedName).isBlank()) {
      clientLog.info("Ignoring JOIN without a usable game id or player name");
      return;
    }
    if (membersBySessionId.containsKey(session.getId())) {
      clientLog.info("Ignoring JOIN from a session that already joined a game");
      return;
    }
    // A JOIN can be processed after its session's disconnect; nothing would ever remove the member.
    if (!session.isOpen()) {
      return;
    }
    if (isBanned(session.getRemoteAddress(), gameId)) {
      refuse(session, BANNED);
      return;
    }

    final Map<String, Member> members = games.computeIfAbsent(gameId, key -> new LinkedHashMap<>());
    final Member member =
        new Member(
            UUID.randomUUID().toString(),
            uniqueName(requestedName, members),
            gameId,
            session,
            members.isEmpty());
    members.put(member.nodeId, member);
    membersBySessionId.put(session.getId(), member);
    // Before the reply, because a client that has read it may send large messages.
    session.admit();

    final List<MemberInfo> memberInfos =
        members.values().stream().map(m -> new MemberInfo(m.nodeId, m.name)).toList();
    send(
        List.of(member),
        control(
            member,
            GameRelayEnvelope.TYPE_WELCOME,
            new WelcomePayload(member.nodeId, member.host, memberInfos)));
    send(
        othersInGame(member),
        control(
            member,
            GameRelayEnvelope.TYPE_MEMBER_JOINED,
            new MemberJoinedPayload(member.nodeId, member.name)));
  }

  private boolean isBanned(final InetAddress address, final String gameId) {
    return bans.contains(new GameBan(gameId, ClientNetwork.of(address)));
  }

  private void refuse(final WebSocketSession session, final String reason) {
    clientLog.info("Refusing a player: {}", reason);
    close(session, reason);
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
                envelope.payload()));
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
      targets.forEach(target -> target.session.send(message));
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
      bans.add(new GameBan(requester.gameId, ClientNetwork.of(target.session.getRemoteAddress())));
    }
    disconnect(target, boot.ban() ? BANNED : "Removed by host");
  }

  /** Invoked by the messaging bus when a session disconnects; cleans up any membership. */
  public synchronized void onDisconnect(final WebSocketSession session) {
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
    targets.forEach(target -> target.session.send(message));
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

  @VisibleForTesting
  public synchronized int memberCount(final String gameId) {
    return games.getOrDefault(gameId, Map.of()).size();
  }
}
