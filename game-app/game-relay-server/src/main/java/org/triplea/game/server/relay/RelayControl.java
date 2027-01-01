package org.triplea.game.server.relay;

import java.util.List;
import javax.annotation.Nullable;
import org.triplea.http.client.lobby.game.relay.JoinPass;
import org.triplea.http.client.lobby.game.relay.JoinPassSigner;

/**
 * Control-message payloads owned by the relay. Each rides as JSON inside {@link
 * GameRelayEnvelope#payload()} for its matching {@code type}. These are NOT opaque — the relay
 * serializes and deserializes them. Kept as small records with primitive/String fields for Gson.
 */
public final class RelayControl {
  /** The reason that the relay gives when it closes the connections of a game without a host. */
  public static final String HOST_LEFT = "The host left the game";

  private RelayControl() {}

  /**
   * {@code JOIN} body. A relay that requires passes reads only the pass and the version, any other
   * relay only the desired display name and the version (and the gameId on the envelope).
   *
   * @param pass A signed {@link JoinPass}, as text from {@link JoinPassSigner}.
   * @param messagesVersion Who has a lower one than the host can't play with it. Older releases
   *     send none, which reads as 0.
   */
  public record JoinPayload(
      @Nullable String playerName, @Nullable String pass, int messagesVersion) {}

  /** {@code CHALLENGE} body: random text to sign with {@link JoinProof}. */
  public record ChallengePayload(String challenge) {}

  /** {@code PROOF} body: the signature from {@link JoinProof#sign}. */
  public record ProofPayload(String signature) {}

  /**
   * A member of a game, as reported to clients. The {@code MEMBER_JOINED} body.
   *
   * @param pass The signed pass the member joined with, or null if the relay does not require one.
   */
  public record MemberInfo(String nodeId, String name, @Nullable String pass) {}

  /**
   * {@code WELCOME} body: the assigned identity plus the current member list.
   *
   * @param messagesVersion That of the host, 0 if it runs an older release.
   * @param resumeToken A secret that lets the member go on over a new connection.
   */
  public record WelcomePayload(
      String nodeId,
      boolean host,
      List<MemberInfo> members,
      int messagesVersion,
      String resumeToken) {}

  /** {@code MEMBER_LEFT}, {@code MEMBER_AWAY} and {@code MEMBER_BACK} body. */
  public record MemberPayload(String nodeId) {}

  /**
   * {@code RESUME} body.
   *
   * @param token From the {@link WelcomePayload}.
   * @param received How many of the relay's messages have arrived.
   */
  public record ResumePayload(String token, long received) {}

  /** {@code RECEIVED} and {@code RESUMED} body: how many messages have arrived. */
  public record ReceivedPayload(long received) {}

  /** {@code BOOT} body: the target to remove and whether to also ban its IP. */
  public record BootPayload(String targetNodeId, boolean ban) {}
}
