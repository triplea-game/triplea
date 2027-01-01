package org.triplea.http.client.lobby.game.relay;

import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.util.Base64;
import javax.annotation.Nullable;
import lombok.experimental.UtilityClass;

/**
 * How a player who asks the lobby for a {@link JoinPass} proves to own the key that is to be in it.
 * Without that, anyone could get a pass with their own name and another player's key.
 *
 * <p>The proof is the key's signature of the player's API key, which only this login and the lobby
 * know, so that it is of no use to anybody else.
 */
@UtilityClass
public class PlayerKeyProof {
  /** Starts what is signed. The same key signs other things, which start with other labels. */
  private static final String PURPOSE = "triplea-relay-player-key";

  /**
   * @param apiKey What the player authenticates with in the same request.
   */
  public static String sign(final PrivateKey playerKey, final String apiKey) {
    return Base64.getEncoder().encodeToString(Ed25519.sign(playerKey, signedBytes(apiKey)));
  }

  /**
   * @throws IllegalArgumentException If the player's key is not an Ed25519 public key.
   */
  public static boolean isValid(
      @Nullable final String playerPublicKey, final String apiKey, @Nullable final String proof) {
    if (playerPublicKey == null || proof == null) {
      return false;
    }
    final byte[] signature;
    try {
      signature = Base64.getDecoder().decode(proof);
    } catch (final IllegalArgumentException e) {
      return false;
    }
    return Ed25519.verify(Ed25519.parsePublicKey(playerPublicKey), signedBytes(apiKey), signature);
  }

  private static byte[] signedBytes(final String apiKey) {
    return (PURPOSE + "\n" + apiKey).getBytes(StandardCharsets.UTF_8);
  }
}
