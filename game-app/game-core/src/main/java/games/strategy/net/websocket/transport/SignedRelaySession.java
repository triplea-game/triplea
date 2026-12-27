package games.strategy.net.websocket.transport;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Strings;
import com.google.gson.Gson;
import games.strategy.engine.message.json.MessageFrames;
import games.strategy.net.INode;
import games.strategy.net.websocket.transport.MessageSignature.Purpose;
import java.nio.ByteBuffer;
import java.security.PublicKey;
import java.time.Duration;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import javax.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.triplea.game.server.relay.GameRelayEnvelope;
import org.triplea.game.server.relay.JoinProof;
import org.triplea.game.server.relay.RelayControl.BootPayload;
import org.triplea.game.server.relay.RelayControl.ChallengePayload;
import org.triplea.game.server.relay.RelayControl.MemberInfo;
import org.triplea.game.server.relay.RelayControl.MemberLeftPayload;
import org.triplea.game.server.relay.RelayControl.ProofPayload;
import org.triplea.game.server.relay.RelayControl.WelcomePayload;
import org.triplea.http.client.lobby.game.relay.Ed25519;
import org.triplea.http.client.lobby.game.relay.JoinPass;

/**
 * One member's side of a game on a relay server. The relay has to pass messages on, but its word is
 * not taken for anything: who the members are and who hosts comes from their passes, and who sent a
 * message from its {@link MessageSignature}.
 *
 * <p><b>Meeting.</b> A member that joins says hello to everyone, with a new ID for its connection.
 * Each of the others answers with a checkpoint, and gets one back. A checkpoint, like any message
 * to one member, is signed for the recipient's connection, so whoever gets one knows that its
 * sender is there now. Until two members have met, they take nothing from each other. Otherwise the
 * relay could give a member who just joined what others sent before.
 *
 * <p><b>Order.</b> Messages to everyone and to one member are counted separately, because a
 * recipient does not see what goes to others. A message to one member states both counts, so it
 * reveals any message before it that is missing, repeated or out of place. Regular checkpoints do
 * so when no other message follows.
 *
 * <p><b>Silence.</b> Members send each other a checkpoint twice a minute, so a relay that holds
 * back all that goes to one member is noticed after ten minutes. Messages to everyone are no sign
 * that the others arrive.
 *
 * <p><b>Failure.</b> A message that is not the next one, or not signed right, ends the connection
 * between the two members, because all that follows builds on what is missing. The recipient does
 * not leave the game, unless the sender is the host: the fault may be the sender's rather than the
 * relay's, and any player could otherwise drive the others out.
 *
 * <p>Envelopes must be handed in by one thread at a time, in order. Other methods are thread safe.
 */
@Slf4j
final class SignedRelaySession {
  private static final Gson GSON = new Gson();
  private static final Duration CHECKPOINT_INTERVAL = Duration.ofSeconds(30);

  /** Longer than the largest message takes on a slow connection, where all else waits behind it. */
  private static final Duration MAX_SILENCE = Duration.ofMinutes(10);

  private final RelayCredentials credentials;
  private final Events events;
  private final Duration checkpointInterval;
  private final LongSupplier nanoTime;

  /** Made here rather than by the relay, which could give out the same one again. */
  private final String connection = UUID.randomUUID().toString();

  /** The other members by node ID, without those that this member has given up on. */
  private final Map<String, Member> members = new ConcurrentHashMap<>();

  /** Keys of guests whom this member, as the host, has banned. */
  private final Set<String> bannedKeys = ConcurrentHashMap.newKeySet();

  /**
   * Connections that any member has had, each with the member's key. Only the thread that hands in
   * envelopes uses it.
   */
  private final Set<String> knownConnections = new HashSet<>();

  private final ScheduledExecutorService timer =
      Executors.newSingleThreadScheduledExecutor(
          Thread.ofVirtual().name("relay-checkpoints").factory());

  private final Object sendLock = new Object();

  /** Guarded by {@link #sendLock}. */
  private long sentToAll;

  private volatile boolean joined;
  private volatile boolean closed;

  /**
   * What the session needs done or has found out. Called without holding a lock, except to send.
   */
  interface Events {
    /** Must not block, and must keep the order of the calls. */
    void sendToRelay(GameRelayEnvelope envelope);

    /** The relay has let us in. */
    void joined(String nodeId, INode localNode);

    void memberAdded(String nodeId, INode node);

    void memberRemoved(String nodeId);

    /** The host, as named by the lobby, is there. Called once, after the host was added. */
    void hostFound(INode host);

    void messageReceived(String nodeId, String payload);

    /** The game cannot go on for this member. The session does nothing more. */
    void mustLeave(String reason);
  }

  /** Another member, and how far the messages between the two of us have got. */
  @RequiredArgsConstructor
  private static final class Member {
    final String nodeId;
    final JoinPass pass;
    final String signedPass;
    final PublicKey key;

    /** Null until the member has told it. */
    @Nullable volatile String connection;

    /** Whether it has sent something that is signed for our connection. */
    volatile boolean met;

    /** When something came that only we get, or when the member joined. */
    volatile long lastHeardNanos;

    // Used only by the thread that hands in envelopes
    long receivedToAll;
    long receivedToUs;

    /** Guarded by {@link SignedRelaySession#sendLock}. */
    long sentToMember;
  }

  /** The relay said something that no relay in order would say. */
  private static class UntrustedRelayException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    UntrustedRelayException(final String message) {
      super(message);
    }
  }

  SignedRelaySession(final RelayCredentials credentials, final Events events) {
    this(credentials, events, CHECKPOINT_INTERVAL, System::nanoTime);
  }

  @VisibleForTesting
  SignedRelaySession(
      final RelayCredentials credentials,
      final Events events,
      final Duration checkpointInterval,
      final LongSupplier nanoTime) {
    this.credentials = credentials;
    this.events = events;
    this.checkpointInterval = checkpointInterval;
    this.nanoTime = nanoTime;
  }

  void onEnvelope(final GameRelayEnvelope envelope) {
    if (closed) {
      return;
    }
    if (GameRelayEnvelope.TYPE_GAME.equals(envelope.type())) {
      onMemberMessage(envelope);
      return;
    }
    try {
      onRelayMessage(envelope);
    } catch (final UntrustedRelayException e) {
      leave("The game server cannot be trusted: " + e.getMessage());
    } catch (final RuntimeException e) {
      log.info("Unreadable message from the relay", e);
      leave("The game server cannot be trusted: it sent a message that cannot be read");
    }
  }

  private void onRelayMessage(final GameRelayEnvelope envelope) {
    final String payload = envelope.payload();
    switch (Strings.nullToEmpty(envelope.type())) {
      case GameRelayEnvelope.TYPE_CHALLENGE ->
          answerChallenge(GSON.fromJson(payload, ChallengePayload.class));
      case GameRelayEnvelope.TYPE_WELCOME ->
          onWelcome(GSON.fromJson(payload, WelcomePayload.class));
      case GameRelayEnvelope.TYPE_MEMBER_JOINED ->
          onMemberJoined(GSON.fromJson(payload, MemberInfo.class));
      case GameRelayEnvelope.TYPE_MEMBER_LEFT ->
          onMemberLeft(GSON.fromJson(payload, MemberLeftPayload.class));
      default -> log.info("Ignoring unexpected relay envelope type: {}", envelope.type());
    }
  }

  private void answerChallenge(final ChallengePayload challenge) {
    final String signature =
        JoinProof.sign(
            credentials.getPlayerKeys().getPrivate(), ourPass().gameId(), challenge.challenge());
    sendToRelay(GameRelayEnvelope.TYPE_PROOF, new ProofPayload(signature));
  }

  private void onWelcome(final WelcomePayload welcome) {
    if (joined) {
      throw new UntrustedRelayException("it let us in twice");
    }
    for (final MemberInfo member : welcome.members()) {
      if (!member.nodeId().equals(welcome.nodeId())) {
        addMember(member);
      } else if (!credentials.getSignedPass().equals(member.pass())) {
        throw new UntrustedRelayException("it changed our pass");
      }
    }
    if (!isHost() && members.values().stream().noneMatch(member -> member.pass.host())) {
      throw new UntrustedRelayException("it let us in without a host");
    }
    // The relay refuses a guest that is older than the host
    if (!isHost() && welcome.messagesVersion() < MessageFrames.VERSION) {
      leave(RelayMessenger.HOST_IS_OLDER);
      return;
    }
    joined = true;
    timer.scheduleWithFixedDelay(
        this::checkConnections,
        checkpointInterval.toMillis(),
        checkpointInterval.toMillis(),
        TimeUnit.MILLISECONDS);
    sendSigned(Purpose.HELLO, null, "");
    final INode localNode =
        toNode(credentials.getPlayerKeys().getPublic(), connection, ourPass().playerName());
    events.joined(welcome.nodeId(), localNode);
    if (isHost()) {
      events.hostFound(localNode);
    }
  }

  private void onMemberJoined(final MemberInfo info) {
    final Member member = addMember(info);
    if (bannedKeys.contains(member.pass.playerPublicKey())) {
      remove(member.nodeId, true);
    }
  }

  private Member addMember(final MemberInfo info) {
    final JoinPass pass =
        credentials
            .getPassVerifier()
            .verify(Strings.nullToEmpty(info.pass()))
            .filter(verified -> verified.gameId().equals(ourPass().gameId()))
            .orElseThrow(
                () ->
                    new UntrustedRelayException(
                        "it let in a player without a pass from the lobby for this game"));
    if (pass.host() && (isHost() || members.values().stream().anyMatch(m -> m.pass.host()))) {
      throw new UntrustedRelayException("it let in a second host");
    }
    // The engine tells players apart by name.
    if (pass.playerName().equals(ourPass().playerName())
        || members.values().stream().anyMatch(m -> m.pass.playerName().equals(pass.playerName()))) {
      throw new UntrustedRelayException("it let in two players with the same name");
    }
    final Member member =
        new Member(
            info.nodeId(), pass, info.pass(), Ed25519.parsePublicKey(pass.playerPublicKey()));
    member.lastHeardNanos = nanoTime.getAsLong();
    if (members.putIfAbsent(info.nodeId(), member) != null) {
      throw new UntrustedRelayException("it gave two players the same ID");
    }
    return member;
  }

  private void onMemberLeft(final MemberLeftPayload left) {
    final Member member = members.remove(left.nodeId());
    if (member == null) {
      return;
    }
    if (member.pass.host()) {
      leave("The host left the game");
    } else if (member.met) {
      events.memberRemoved(member.nodeId);
    }
  }

  private void onMemberMessage(final GameRelayEnvelope envelope) {
    final Member sender = members.get(Strings.nullToEmpty(envelope.from()));
    if (sender == null) {
      // Still on its way when we gave up on the sender.
      return;
    }
    final boolean toAll = envelope.to() == null;
    final MessageSignature signature = MessageSignature.parse(envelope.signature()).orElse(null);
    if (toAll && !sender.met && signature != null && signature.purpose() == Purpose.GAME_MESSAGE) {
      // Sent before the sender knew of us. Its checkpoint tells which message is our first.
      return;
    }
    if (signature == null
        || !signature.isValid(
            sender.key,
            sender.signedPass,
            ourPass().gameId(),
            toAll ? MessageSignature.EVERYONE : recipient(ourKey(), connection),
            envelope.payload())
        || !isNext(sender, signature, toAll)) {
      giveUpOn(sender, "a message was lost or changed on its way");
      return;
    }
    if (!toAll) {
      sender.lastHeardNanos = nanoTime.getAsLong();
    }
    if (signature.purpose() == Purpose.HELLO) {
      meet(sender, signature.connection());
      return;
    }
    if (toAll) {
      sender.receivedToAll++;
    } else {
      sender.receivedToUs++;
    }
    if (signature.purpose() == Purpose.GAME_MESSAGE) {
      events.messageReceived(sender.nodeId, envelope.payload());
    } else if (!sender.met) {
      sender.receivedToAll = signature.sentToAll();
      if (sender.connection == null) {
        meet(sender, signature.connection());
      }
      sender.met = true;
      final INode node = toNode(sender.key, signature.connection(), sender.pass.playerName());
      events.memberAdded(sender.nodeId, node);
      if (sender.pass.host()) {
        events.hostFound(node);
      }
    }
  }

  /** Whether this is the message that must come next, as far as its counts tell. */
  private boolean isNext(
      final Member sender, final MessageSignature signature, final boolean toAll) {
    final boolean connectionIsRight =
        sender.connection == null
            ? !knownConnections.contains(recipient(sender.key, signature.connection()))
            : sender.connection.equals(signature.connection());
    if (!connectionIsRight) {
      return false;
    }
    return switch (signature.purpose()) {
      case HELLO -> toAll && sender.connection == null;
      case CHECKPOINT ->
          !toAll
              && signature.sentToRecipient() == sender.receivedToUs + 1
              && (!sender.met || signature.sentToAll() == sender.receivedToAll);
      case GAME_MESSAGE ->
          sender.met
              && signature.sentToRecipient() == (toAll ? 0 : sender.receivedToUs + 1)
              && signature.sentToAll() == sender.receivedToAll + (toAll ? 1 : 0);
    };
  }

  /** Notes the member's connection, and shows the member that we are there. */
  private void meet(final Member member, final String memberConnection) {
    knownConnections.add(recipient(member.key, memberConnection));
    member.connection = memberConnection;
    sendSigned(Purpose.CHECKPOINT, member, "");
  }

  /** Ends the connection to one member. */
  private void giveUpOn(final Member member, final String problem) {
    if (!members.remove(member.nodeId, member)) {
      return;
    }
    if (member.pass.host()) {
      leave("The connection to the host is broken: " + problem);
      return;
    }
    log.info("Dropping {}: {}", member.pass.playerName(), problem);
    if (isHost()) {
      sendToRelay(GameRelayEnvelope.TYPE_BOOT, new BootPayload(member.nodeId, false));
    }
    if (member.met) {
      events.memberRemoved(member.nodeId);
    }
  }

  /**
   * Removes a guest, which only the host can do. The relay is asked to disconnect the guest, but
   * the host takes nothing more from the guest whether it does or not.
   *
   * @param ban Whether to keep the guest out when it comes back.
   */
  void remove(final String nodeId, final boolean ban) {
    final Member member = members.remove(nodeId);
    if (member == null) {
      return;
    }
    if (ban) {
      bannedKeys.add(member.pass.playerPublicKey());
    }
    sendToRelay(GameRelayEnvelope.TYPE_BOOT, new BootPayload(nodeId, ban));
    if (member.met) {
      events.memberRemoved(nodeId);
    }
  }

  private void leave(final String reason) {
    close();
    events.mustLeave(reason);
  }

  /** Sends a game message to one member, or to everyone if the node ID is null. */
  void send(@Nullable final String toNodeId, final String payload) {
    final Member recipient = toNodeId == null ? null : members.get(toNodeId);
    if (toNodeId == null || (recipient != null && recipient.met)) {
      sendSigned(Purpose.GAME_MESSAGE, recipient, payload);
    }
  }

  private void sendSigned(
      final Purpose purpose, @Nullable final Member recipient, final String payload) {
    final String text = MessageSignature.asSent(payload);
    final byte[] hash = MessageSignature.hash(text);
    // Messages must leave in the order of their numbers.
    synchronized (sendLock) {
      if (recipient != null) {
        recipient.sentToMember++;
      } else if (purpose == Purpose.GAME_MESSAGE) {
        sentToAll++;
      }
      final MessageSignature signature =
          MessageSignature.sign(
              credentials.getPlayerKeys().getPrivate(),
              credentials.getSignedPass(),
              purpose,
              ourPass().gameId(),
              recipient == null
                  ? MessageSignature.EVERYONE
                  : recipient(recipient.key, recipient.connection),
              connection,
              sentToAll,
              recipient == null ? 0 : recipient.sentToMember,
              hash);
      events.sendToRelay(
          new GameRelayEnvelope(
              ourPass().gameId(),
              recipient == null ? null : recipient.nodeId,
              null,
              GameRelayEnvelope.TYPE_GAME,
              text,
              signature.toText()));
    }
  }

  private void sendToRelay(final String type, final Object payload) {
    events.sendToRelay(
        new GameRelayEnvelope(ourPass().gameId(), null, null, type, GSON.toJson(payload)));
  }

  private void checkConnections() {
    try {
      sendCheckpoints();
      dropSilentMembers(MAX_SILENCE);
    } catch (final RuntimeException e) {
      // The timer would stop.
      log.error("Failed to check the connections to the other players", e);
    }
  }

  void sendCheckpoints() {
    members.values().stream()
        .filter(member -> member.connection != null)
        .forEach(member -> sendSigned(Purpose.CHECKPOINT, member, ""));
  }

  /** Notices a relay that holds back everything from a member, its checkpoints included. */
  void dropSilentMembers(final Duration maxSilence) {
    final long now = nanoTime.getAsLong();
    for (final Member member : members.values()) {
      if (now - member.lastHeardNanos > maxSilence.toNanos()) {
        giveUpOn(member, "nothing has arrived for " + maxSilence.toMinutes() + " minutes");
      }
    }
  }

  void close() {
    closed = true;
    timer.shutdown();
  }

  private JoinPass ourPass() {
    return credentials.getPass();
  }

  private PublicKey ourKey() {
    return credentials.getPlayerKeys().getPublic();
  }

  private boolean isHost() {
    return ourPass().host();
  }

  /**
   * Names one connection of one player. The key alone would let the relay give a player who rejoins
   * what was sent to the lost connection, and the ID alone could be another player's.
   */
  private static String recipient(final PublicKey playerKey, final String connection) {
    return Ed25519.toText(playerKey) + "/" + connection;
  }

  /** Every member gets the same result, whichever node IDs the relay has told them. */
  private static INode toNode(
      final PublicKey playerKey, final String connection, final String playerName) {
    final ByteBuffer hash =
        ByteBuffer.wrap(MessageSignature.hash(recipient(playerKey, connection)));
    return RelayNodeIdentity.toNode(
        new UUID(hash.getLong(), hash.getLong()).toString(), playerName);
  }
}
