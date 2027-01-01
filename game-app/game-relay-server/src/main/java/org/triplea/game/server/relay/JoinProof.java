package org.triplea.game.server.relay;

import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.util.Base64;
import lombok.experimental.UtilityClass;
import org.triplea.http.client.lobby.game.relay.Ed25519;
import org.triplea.http.client.lobby.game.relay.JoinPass;

/**
 * How a player proves to be the owner of a {@link JoinPass}: by signing a random challenge from the
 * relay with the private key that belongs to the pass.
 */
@UtilityClass
public class JoinProof {
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final int RANDOM_BYTES = 32;

  /**
   * Starts all that is signed here, so that a relay cannot pass off something else as a challenge
   * and have the player sign it.
   */
  private static final String PURPOSE = "triplea-relay-join";

  /** Makes a challenge, or anything else that nobody may guess. */
  static String newRandomText() {
    final byte[] bytes = new byte[RANDOM_BYTES];
    RANDOM.nextBytes(bytes);
    return Base64.getEncoder().encodeToString(bytes);
  }

  /** The {@code PROOF} that a client sends in answer to a {@code CHALLENGE}. */
  public static String sign(
      final PrivateKey playerKey, final String gameId, final String challenge) {
    return Base64.getEncoder()
        .encodeToString(Ed25519.sign(playerKey, signedBytes(gameId, challenge)));
  }

  static boolean isValid(final JoinPass pass, final String challenge, final String signature) {
    try {
      return Ed25519.verify(
          Ed25519.parsePublicKey(pass.playerPublicKey()),
          signedBytes(pass.gameId(), challenge),
          Base64.getDecoder().decode(signature));
    } catch (final IllegalArgumentException e) {
      return false;
    }
  }

  private static byte[] signedBytes(final String gameId, final String challenge) {
    // Encoded, the game ID cannot contain the separator and so cannot run into the challenge.
    final String encodedGameId =
        Base64.getEncoder().encodeToString(gameId.getBytes(StandardCharsets.UTF_8));
    return String.join("\n", PURPOSE, encodedGameId, challenge).getBytes(StandardCharsets.UTF_8);
  }
}
