package org.triplea.http.client.lobby.game.relay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.KeyPair;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PlayerKeyProofTest {
  private final KeyPair keys = Ed25519.generateKeyPair();
  private final String publicKey = Ed25519.toText(keys.getPublic());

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
  void refusesKeyThatIsNoKey() {
    final String proof = PlayerKeyProof.sign(keys.getPrivate(), "api-key");

    assertThatThrownBy(() -> PlayerKeyProof.isValid("not a key", "api-key", proof))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
