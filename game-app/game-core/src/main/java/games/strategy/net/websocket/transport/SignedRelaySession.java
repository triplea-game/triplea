package games.strategy.net.websocket.transport;

import com.google.common.base.Strings;
import com.google.gson.Gson;
import games.strategy.net.INode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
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
import org.triplea.http.client.lobby.game.relay.JoinPass;

/**
 * One member's side of a game on a relay server. The relay has to pass messages on, but who the
 * members are and who hosts comes from their passes, which the lobby has signed.
 *
 * <p>Envelopes must be handed in by one thread at a time, in order. Other methods are thread safe.
 */
@Slf4j
@RequiredArgsConstructor
final class SignedRelaySession {
  private static final Gson GSON = new Gson();

  private final RelayCredentials credentials;
  private final Events events;

  /** The other members by node ID. */
  private final Map<String, Member> members = new ConcurrentHashMap<>();

  /** Keys of guests whom this member, as the host, has banned. */
  private final Set<String> bannedKeys = ConcurrentHashMap.newKeySet();

  private volatile boolean joined;
  private volatile boolean closed;

  /** What the session needs done or has found out. Called without holding a lock. */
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

  /** Another member. */
  private record Member(String nodeId, JoinPass pass) {}

  /** The relay said something that no relay in order would say. */
  private static class UntrustedRelayException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    UntrustedRelayException(final String message) {
      super(message);
    }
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
    final List<Member> others = new ArrayList<>();
    for (final MemberInfo member : welcome.members()) {
      if (!member.nodeId().equals(welcome.nodeId())) {
        others.add(addMember(member));
      } else if (!credentials.getSignedPass().equals(member.pass())) {
        throw new UntrustedRelayException("it changed our pass");
      }
    }
    if (!isHost() && others.stream().noneMatch(member -> member.pass.host())) {
      throw new UntrustedRelayException("it let us in without a host");
    }
    joined = true;
    final INode localNode = RelayNodeIdentity.toNode(welcome.nodeId(), ourPass().playerName());
    events.joined(welcome.nodeId(), localNode);
    if (isHost()) {
      events.hostFound(localNode);
    }
    others.forEach(this::announce);
  }

  private void onMemberJoined(final MemberInfo info) {
    final Member member = addMember(info);
    if (bannedKeys.contains(member.pass.playerPublicKey())) {
      remove(member.nodeId, true);
    } else {
      announce(member);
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
    final Member member = new Member(info.nodeId(), pass);
    if (members.putIfAbsent(info.nodeId(), member) != null) {
      throw new UntrustedRelayException("it gave two players the same ID");
    }
    return member;
  }

  private void announce(final Member member) {
    final INode node = RelayNodeIdentity.toNode(member.nodeId, member.pass.playerName());
    events.memberAdded(member.nodeId, node);
    if (member.pass.host()) {
      events.hostFound(node);
    }
  }

  private void onMemberLeft(final MemberLeftPayload left) {
    final Member member = members.remove(left.nodeId());
    if (member == null) {
      return;
    }
    if (member.pass.host()) {
      leave("The host left the game");
    } else {
      events.memberRemoved(member.nodeId);
    }
  }

  private void onMemberMessage(final GameRelayEnvelope envelope) {
    final String sender = Strings.nullToEmpty(envelope.from());
    if (members.containsKey(sender)) {
      events.messageReceived(sender, envelope.payload());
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
    events.memberRemoved(nodeId);
  }

  private void leave(final String reason) {
    close();
    events.mustLeave(reason);
  }

  /** Sends a game message to one member, or to everyone if the node ID is null. */
  void send(@Nullable final String toNodeId, final String payload) {
    events.sendToRelay(
        new GameRelayEnvelope(
            ourPass().gameId(), toNodeId, null, GameRelayEnvelope.TYPE_GAME, payload));
  }

  private void sendToRelay(final String type, final Object payload) {
    events.sendToRelay(
        new GameRelayEnvelope(ourPass().gameId(), null, null, type, GSON.toJson(payload)));
  }

  void close() {
    closed = true;
  }

  private JoinPass ourPass() {
    return credentials.getPass();
  }

  private boolean isHost() {
    return ourPass().host();
  }
}
