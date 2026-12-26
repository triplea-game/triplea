package games.strategy.engine.framework.relay;

import com.google.common.base.Strings;
import java.security.KeyPair;
import java.util.Base64;
import org.triplea.http.client.lobby.game.relay.Ed25519;

/**
 * A player's key pair as text, to store it or hand it to another process.
 *
 * @param privateKey Base64 of the key's PKCS #8 encoding.
 */
record PlayerKeys(String publicKey, String privateKey) {

  static PlayerKeys of(final KeyPair keys) {
    return new PlayerKeys(
        Ed25519.toText(keys.getPublic()),
        Base64.getEncoder().encodeToString(keys.getPrivate().getEncoded()));
  }

  /**
   * @throws IllegalArgumentException If these are not two keys.
   */
  KeyPair toKeyPair() {
    return new KeyPair(
        Ed25519.parsePublicKey(Strings.nullToEmpty(publicKey)),
        Ed25519.parsePrivateKey(Strings.nullToEmpty(privateKey)));
  }

  /** Leaves out the private key, so that it can't end up in a log. */
  @Override
  public String toString() {
    return "PlayerKeys[publicKey=" + publicKey + "]";
  }
}
