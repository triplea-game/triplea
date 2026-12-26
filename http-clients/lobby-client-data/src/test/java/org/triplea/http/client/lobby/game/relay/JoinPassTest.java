package org.triplea.http.client.lobby.game.relay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JoinPassTest {
  private final KeyPair lobbyKeys = Ed25519.generateKeyPair();
  private final JoinPassSigner signer =
      new JoinPassSigner(lobbyKeys.getPrivate(), lobbyKeys.getPublic());
  private final JoinPassVerifier verifier = new JoinPassVerifier(List.of(lobbyKeys.getPublic()));

  /**
   * Lobby, relay and game client are released separately, so each must read the passes of the
   * others' versions. The keys and the signature were made with openssl.
   */
  @Test
  @DisplayName("The text of a pass stays the same between versions")
  void textFormatIsStable() {
    final String privateKey = "MC4CAQAwBQYDK2VwBCIEICrezaGbfYKiuhM9qW2BF97hk+N1hODoGIqsCIMdg0Fj";
    final String publicKey = "MCowBQYDK2VwAyEA1QZPBd0bx5os+W0YFdIHBxqwiboYlCVKjN/4k6JDkWI=";
    final String signedPass =
        "d019aa27ad5211cd."
            + "eyJnYW1lSWQiOiJnYW1lLTEiLCJwbGF5ZXJOYW1lIjoiRMOkbiIsImhvc3QiOnRydWUsInBsYXllclB1Ymxp"
            + "Y0tleSI6InBsYXllci1rZXkiLCJpc3N1ZWRBdEVwb2NoU2Vjb25kIjoxMDAwLCJleHBpcmVzQXRFcG9jaFNl"
            + "Y29uZCI6MjAwMH0."
            + "AU_xVZxh1A7dJem6v-oTd7L9FQfPzZ2bhXWYY2ls2fp3fCj0aAXq5Ao_0AxyTTXCfHeVrBGQN--H-q_TZ9_1"
            + "DA";
    final JoinPass pass = new JoinPass("game-1", "Dän", true, "player-key", 1000, 2000);

    assertThat(JoinPassVerifier.parse(publicKey).verify(signedPass)).contains(pass);
    assertThat(
            new JoinPassSigner(
                    Ed25519.parsePrivateKey(privateKey), Ed25519.parsePublicKey(publicKey))
                .sign(pass))
        .isEqualTo(signedPass);
  }

  @Test
  @DisplayName("A pass lets its player join until it expires")
  void passExpires() {
    final String signedPass = signer.sign(new JoinPass("game", "Dan", false, "key", 1000, 2000));

    assertThat(verifier.verifyForJoining(signedPass, Instant.ofEpochSecond(1999))).isPresent();
    assertThat(verifier.verifyForJoining(signedPass, Instant.ofEpochSecond(2000))).isEmpty();
  }

  @Test
  @DisplayName("The pass of a member who joined earlier can be checked after it expired")
  void expiredPassIsStillGenuine() {
    final JoinPass pass = new JoinPass("game", "Dan", false, "key", 1000, 2000);

    assertThat(verifier.verify(signer.sign(pass))).contains(pass);
  }

  @Test
  @DisplayName("A pass is refused if any part of it was changed")
  void changedPassIsRefused() {
    final String signedPass = signer.sign(new JoinPass("game", "Dan", false, "key", 1000, 2000));
    final String[] parts = signedPass.split("\\.");
    final String asHost =
        new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8)
            .replace("\"host\":false", "\"host\":true");

    assertThat(
            verifier.verify(
                parts[0]
                    + "."
                    + Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(asHost.getBytes(StandardCharsets.UTF_8))
                    + "."
                    + parts[2]))
        .isEmpty();
  }

  @Test
  @DisplayName("A pass that someone else signed is refused, also under the lobby's key ID")
  void passOfAnotherSignerIsRefused() {
    final KeyPair otherKeys = Ed25519.generateKeyPair();
    final JoinPass pass = new JoinPass("game", "Dan", true, "key", 1000, 2000);
    final String foreign =
        new JoinPassSigner(otherKeys.getPrivate(), otherKeys.getPublic()).sign(pass);
    final String lobbyKeyId = signer.sign(pass).split("\\.")[0];

    assertThat(verifier.verify(foreign)).isEmpty();
    assertThat(verifier.verify(lobbyKeyId + foreign.substring(foreign.indexOf('.')))).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "x", "..", "a.b", "a.b.c", "a.b.c.d"})
  void textThatIsNoPassIsRefused(final String text) {
    assertThat(verifier.verify(text)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "%", "AAAA"})
  @DisplayName("A pass of a known key with a malformed signature is refused")
  void malformedSignatureIsRefused(final String signature) {
    final String signedPass = signer.sign(new JoinPass("game", "Dan", false, "key", 1000, 2000));

    assertThat(
            verifier.verify(signedPass.substring(0, signedPass.lastIndexOf('.') + 1) + signature))
        .isEmpty();
  }

  @Test
  @DisplayName("While the lobby changes keys, passes signed with either are accepted")
  void severalLobbyKeys() {
    final KeyPair newKeys = Ed25519.generateKeyPair();
    final JoinPass pass = new JoinPass("game", "Dan", false, "key", 1000, 2000);
    final JoinPassVerifier both =
        JoinPassVerifier.parse(
            Ed25519.toText(lobbyKeys.getPublic()) + "," + Ed25519.toText(newKeys.getPublic()));

    assertThat(both.verify(signer.sign(pass))).contains(pass);
    assertThat(
            both.verify(new JoinPassSigner(newKeys.getPrivate(), newKeys.getPublic()).sign(pass)))
        .contains(pass);
  }

  /** An empty setting must not turn into a verifier that has no keys, or into none at all. */
  @ParameterizedTest
  @ValueSource(strings = {"", " ", ",", "not a key", "AAAA", "MAowBQYDK2VwAwEA"})
  void lobbyKeysThatCannotBeReadAreAnError(final String lobbyKeys) {
    assertThatThrownBy(() -> JoinPassVerifier.parse(lobbyKeys))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("A signer refuses a public key that does not belong to its private key")
  void mismatchedKeysAreAnError() {
    assertThatThrownBy(
            () -> new JoinPassSigner(lobbyKeys.getPrivate(), Ed25519.generateKeyPair().getPublic()))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
