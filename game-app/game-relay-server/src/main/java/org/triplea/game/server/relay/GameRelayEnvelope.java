package org.triplea.game.server.relay;

import java.util.Set;
import javax.annotation.Nullable;
import org.triplea.http.client.web.socket.MessageEnvelope;
import org.triplea.http.client.web.socket.messages.MessageType;
import org.triplea.http.client.web.socket.messages.WebSocketMessage;

/**
 * The frame the relay routes on, carried as JSON inside a {@link MessageEnvelope}.
 *
 * <p>The relay reads ONLY the routing header ({@code gameId}, {@code to}, {@code from}, {@code
 * type}). For data messages the {@code payload} is opaque (base64 supplied by the peer) and the
 * relay never decodes it. For control messages ({@code JOIN}/{@code BOOT}/…) the relay owns the
 * payload shape and deserializes it into the matching {@link RelayControl} record.
 *
 * <p>All fields are String so Gson serialization stays trivial and backward compatible (per {@link
 * WebSocketMessage}).
 *
 * @param gameId Game room this message belongs to.
 * @param to Destination nodeId, or null to broadcast to all other members of the game.
 * @param from Origin nodeId (the relay re-stamps this with the authoritative id on forward).
 * @param type Routing/control type; see the {@code TYPE_*} constants.
 * @param payload Opaque data payload (data messages) or control-message JSON (control messages).
 * @param signature The sender's signature of a data message, for the recipients to check, or null
 *     in games without passes. The relay passes it on as it is.
 */
public record GameRelayEnvelope(
    @Nullable String gameId,
    @Nullable String to,
    @Nullable String from,
    String type,
    @Nullable String payload,
    @Nullable String signature)
    implements WebSocketMessage {

  public GameRelayEnvelope(
      @Nullable final String gameId,
      @Nullable final String to,
      @Nullable final String from,
      final String type,
      @Nullable final String payload) {
    this(gameId, to, from, type, payload, null);
  }

  public static final MessageType<GameRelayEnvelope> TYPE = MessageType.of(GameRelayEnvelope.class);

  /** Client -> relay: join a game; payload is a {@link RelayControl.JoinPayload}. */
  public static final String TYPE_JOIN = "JOIN";

  /**
   * Relay -> joining client: prove that the pass is yours ({@link RelayControl.ChallengePayload}).
   */
  public static final String TYPE_CHALLENGE = "CHALLENGE";

  /** Client -> relay: the answer to a challenge ({@link RelayControl.ProofPayload}). */
  public static final String TYPE_PROOF = "PROOF";

  /**
   * Relay -> joining client: assigned nodeId, host flag and member list ({@link
   * RelayControl.WelcomePayload}).
   */
  public static final String TYPE_WELCOME = "WELCOME";

  /** Relay -> other members: a member joined ({@link RelayControl.MemberInfo}). */
  public static final String TYPE_MEMBER_JOINED = "MEMBER_JOINED";

  /** Relay -> other members: a member left ({@link RelayControl.MemberPayload}). */
  public static final String TYPE_MEMBER_LEFT = "MEMBER_LEFT";

  /** Host client -> relay: boot a target nodeId ({@link RelayControl.BootPayload}). */
  public static final String TYPE_BOOT = "BOOT";

  /**
   * Either way: how many messages have arrived ({@link RelayControl.ReceivedPayload}), so that the
   * other end need not keep them any longer. Only {@link #isKept kept} messages count.
   */
  public static final String TYPE_RECEIVED = "RECEIVED";

  /**
   * Client -> relay, on a new connection: go on where the old one broke ({@link
   * RelayControl.ResumePayload}).
   */
  public static final String TYPE_RESUME = "RESUME";

  /**
   * Relay -> resuming client: how many of its messages have arrived ({@link
   * RelayControl.ReceivedPayload}). What the client has missed follows.
   */
  public static final String TYPE_RESUMED = "RESUMED";

  /**
   * Relay -> other members: a member's connection has been broken for some seconds ({@link
   * RelayControl.MemberPayload}).
   */
  public static final String TYPE_MEMBER_AWAY = "MEMBER_AWAY";

  /**
   * Relay -> other members: a member that was away is back ({@link RelayControl.MemberPayload}).
   */
  public static final String TYPE_MEMBER_BACK = "MEMBER_BACK";

  private static final Set<String> TYPES_OF_ONE_CONNECTION =
      Set.of(
          TYPE_JOIN,
          TYPE_CHALLENGE,
          TYPE_PROOF,
          TYPE_WELCOME,
          TYPE_RECEIVED,
          TYPE_RESUME,
          TYPE_RESUMED);

  /** Opaque game traffic routed within a game by {@code to}/broadcast. */
  public static final String TYPE_GAME = "GAME";

  /**
   * Whether the sender keeps this message until it has arrived, and sends it again if the
   * connection breaks. The others are about joining or the connection itself.
   */
  public boolean isKept() {
    return !TYPES_OF_ONE_CONNECTION.contains(type);
  }

  @Override
  public MessageEnvelope toEnvelope() {
    return MessageEnvelope.packageMessage(TYPE, this);
  }
}
