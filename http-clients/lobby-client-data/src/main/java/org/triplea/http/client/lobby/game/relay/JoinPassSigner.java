package org.triplea.http.client.lobby.game.relay;

import com.google.gson.Gson;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.Base64;

/** Signs join passes; used by the lobby, the only holder of the private key. */
public class JoinPassSigner {
  private static final Gson GSON = new Gson();

  private final PrivateKey privateKey;
  private final String keyId;

  /**
   * @throws IllegalArgumentException If the keys do not belong together.
   */
  public JoinPassSigner(final PrivateKey privateKey, final PublicKey publicKey) {
    final byte[] sample = {1};
    if (!Ed25519.verify(publicKey, sample, Ed25519.sign(privateKey, sample))) {
      throw new IllegalArgumentException("The private and the public key are not a pair");
    }
    this.privateKey = privateKey;
    keyId = JoinPassVerifier.keyId(publicKey);
  }

  /** Returns {@code <key id>.<pass as JSON>.<signature of all before it>}, the last two encoded. */
  public String sign(final JoinPass pass) {
    final String signedPart =
        keyId + "." + encode(GSON.toJson(pass).getBytes(StandardCharsets.UTF_8));
    final byte[] signature = Ed25519.sign(privateKey, signedPart.getBytes(StandardCharsets.UTF_8));
    return signedPart + "." + encode(signature);
  }

  private static String encode(final byte[] bytes) {
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }
}
