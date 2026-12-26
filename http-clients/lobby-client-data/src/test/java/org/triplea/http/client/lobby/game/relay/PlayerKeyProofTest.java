package org.triplea.http.client.lobby.game.relay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.KeyPair;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PlayerKeyProofTest {
  private final KeyPair keys = Ed25519.generateKeyPair();
  private final String publicKey = Ed25519.toText(keys.getPublic());

  /**
   * The lobby and the game client are released separately. The keys and the signature were made
   * with openssl.
   */
  @Test
  @DisplayName("The text of a proof stays the same between versions")
  void textFormatIsStable() {
    final String privateKey = "MC4CAQAwBQYDK2VwBCIEICrezaGbfYKiuhM9qW2BF97hk+N1hODoGIqsCIMdg0Fj";
    final String fixedPublicKey = "MCowBQYDK2VwAyEA1QZPBd0bx5os+W0YFdIHBxqwiboYlCVKjN/4k6JDkWI=";
    final String proof =
        "P3eSKyl3qf46hOpuI2UB+jit0k6GyEiKFZBmRiLp4nD7nugW/zje7OacOvwwJE7ySXyKC/4S8wzu0NgSWzq5Bg==";

    assertThat(PlayerKeyProof.isValid(fixedPublicKey, "api-key", proof)).isTrue();
    assertThat(PlayerKeyProof.sign(Ed25519.parsePrivateKey(privateKey), "api-key"))
        .isEqualTo(proof);
  }

  @Test
  @DisplayName("The owner of a key can prove it for the login that it is used with")
  void ownKey() {
    final String proof = PlayerKeyProof.sign(keys.getPrivate(), "api-key");

    assertThat(PlayerKeyProof.isValid(publicKey, "api-key", proof)).isTrue();
  }

  @Test
  @DisplayName("Nobody can prove to own another player's key, also not with that player's proof")
  void foreignKey() {
    final String ownersProof = PlayerKeyProof.sign(keys.getPrivate(), "api-key");
    final String ownProof =
        PlayerKeyProof.sign(Ed25519.generateKeyPair().getPrivate(), "other-api-key");

    assertThat(PlayerKeyProof.isValid(publicKey, "other-api-key", ownersProof)).isFalse();
    assertThat(PlayerKeyProof.isValid(publicKey, "other-api-key", ownProof)).isFalse();
  }

  @Test
  @DisplayName("Text that is no signature proves nothing")
  void noSignature() {
    assertThat(PlayerKeyProof.isValid(publicKey, "api-key", null)).isFalse();
    assertThat(PlayerKeyProof.isValid(publicKey, "api-key", "")).isFalse();
    assertThat(PlayerKeyProof.isValid(publicKey, "api-key", "%")).isFalse();
  }

  @Test
  void proofWithoutAKeyProvesNothing() {
    final String proof = PlayerKeyProof.sign(keys.getPrivate(), "api-key");

    assertThat(PlayerKeyProof.isValid(null, "api-key", proof)).isFalse();
  }

  @Test
  void refusesKeyThatIsNoKey() {
    final String proof = PlayerKeyProof.sign(keys.getPrivate(), "api-key");

    assertThatThrownBy(() -> PlayerKeyProof.isValid("not a key", "api-key", proof))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
