package games.strategy.net.websocket.transport;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.Arrays;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nullable;
import lombok.AllArgsConstructor;
import org.triplea.game.server.relay.GameRelayEnvelope;
import org.triplea.http.client.lobby.game.relay.Ed25519;

/**
 * What a member of a game adds to a message, so that the recipients can tell who sent it, to whom,
 * and as which of its messages. {@link GameRelayEnvelope#signature()} carries it as text.
 *
 * <p>The signature covers all of it, and also the sender's pass, the game ID, the recipient and the
 * payload, which the recipient must know anyway. The key alone does not tell who the sender is: the
 * lobby gives a pass with any key and another name to anyone who asks.
 *
 * @param connection The ID that the sender gave its connection, a UUID.
 * @param sentToAll How many messages the sender has sent to everyone, with this one if it is.
 * @param sentToRecipient How many messages the sender has sent to this one recipient, with this
 *     one; 0 if this one is to everyone.
 * @param signature The Ed25519 signature, in Base64.
 */
record MessageSignature(
    Purpose purpose, String connection, long sentToAll, long sentToRecipient, String signature) {

  /** Stands for the recipient of a message to everyone. */
  static final String EVERYONE = "everyone";

  /**
   * Starts all that is signed, so that nothing signed for one purpose can be passed off as another.
   * The player's key also signs the relay's challenges, which start with another label.
   */
  @AllArgsConstructor
  enum Purpose {
    HELLO("triplea-relay-hello"),
    CHECKPOINT("triplea-relay-checkpoint"),
    GAME_MESSAGE("triplea-relay-game-message");

    private final String label;
  }

  /**
   * @param senderPass The sender's pass as text, as the lobby signed it.
   */
  static MessageSignature sign(
      final PrivateKey senderKey,
      final String senderPass,
      final Purpose purpose,
      final String gameId,
      final String recipient,
      final String connection,
      final long sentToAll,
      final long sentToRecipient,
      final byte[] payloadHash) {
    final byte[] message =
        signedBytes(
            senderPass,
            purpose,
            gameId,
            recipient,
            connection,
            sentToAll,
            sentToRecipient,
            payloadHash);
    return new MessageSignature(
        purpose, connection, sentToAll, sentToRecipient, encode(Ed25519.sign(senderKey, message)));
  }

  /**
   * @param senderPass The pass that the member has whom the relay names as the sender.
   */
  boolean isValid(
      final PublicKey senderKey,
      final String senderPass,
      final String gameId,
      final String recipient,
      @Nullable final String payload) {
    return payload != null
        && payload.equals(asSent(payload))
        && Ed25519.verify(
            senderKey,
            signedBytes(
                senderPass,
                purpose,
                gameId,
                recipient,
                connection,
                sentToAll,
                sentToRecipient,
                hash(payload)),
            Base64.getDecoder().decode(signature));
  }

  /**
   * The payload as it arrives. Text can hold halves of surrogate pairs, which UTF-8 turns into '?'.
   * So that these are not taken for the '?' that was signed, a sender signs and sends the text
   * without them, and a recipient refuses them.
   */
  static String asSent(final String payload) {
    return new String(payload.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
  }

  /**
   * Signing the hash rather than the text itself takes a quarter of the time for a large message,
   * because Ed25519 reads what it signs twice.
   */
  static byte[] hash(final String text) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
    } catch (final GeneralSecurityException e) {
      throw new IllegalStateException("Every Java platform must support SHA-256", e);
    }
  }

  private static byte[] signedBytes(
      final String senderPass,
      final Purpose purpose,
      final String gameId,
      final String recipient,
      final String connection,
      final long sentToAll,
      final long sentToRecipient,
      final byte[] payloadHash) {
    // The game ID is encoded because it could contain the separator; the others cannot.
    return String.join(
            "\n",
            purpose.label,
            encode(hash(senderPass)),
            encode(gameId.getBytes(StandardCharsets.UTF_8)),
            recipient,
            connection,
            Long.toString(sentToAll),
            Long.toString(sentToRecipient),
            encode(payloadHash))
        .getBytes(StandardCharsets.UTF_8);
  }

  String toText() {
    return String.join(
        ".",
        purpose.label,
        connection,
        Long.toString(sentToAll),
        Long.toString(sentToRecipient),
        signature);
  }

  /** Returns empty if the text is not a signature. This does not check it, see {@link #isValid}. */
  static Optional<MessageSignature> parse(@Nullable final String text) {
    final String[] parts = text == null ? new String[0] : text.split("\\.", -1);
    if (parts.length != 5) {
      return Optional.empty();
    }
    try {
      final Purpose purpose =
          Arrays.stream(Purpose.values())
              .filter(value -> value.label.equals(parts[0]))
              .findAny()
              .orElseThrow(IllegalArgumentException::new);
      final String connection = UUID.fromString(parts[1]).toString();
      Base64.getDecoder().decode(parts[4]);
      return Optional.of(
          new MessageSignature(
              purpose, connection, Long.parseLong(parts[2]), Long.parseLong(parts[3]), parts[4]));
    } catch (final IllegalArgumentException e) {
      return Optional.empty();
    }
  }

  private static String encode(final byte[] bytes) {
    return Base64.getEncoder().encodeToString(bytes);
  }
}
