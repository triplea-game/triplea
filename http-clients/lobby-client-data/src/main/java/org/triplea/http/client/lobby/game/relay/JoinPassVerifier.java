package org.triplea.http.client.lobby.game.relay;

import com.google.gson.Gson;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;

/**
 * Checks join passes against the lobby's public keys; used by the relay to admit players, and by
 * players to learn from the lobby rather than from the relay who the others are and who hosts.
 */
public class JoinPassVerifier {
  private static final Gson GSON = new Gson();

  private final Map<String, PublicKey> lobbyKeysById = new HashMap<>();

  /** Takes several keys, so that passes signed with the old one still work while it is replaced. */
  public JoinPassVerifier(final Collection<PublicKey> lobbyKeys) {
    if (lobbyKeys.isEmpty()) {
      throw new IllegalArgumentException("At least one lobby key is needed");
    }
    lobbyKeys.forEach(key -> lobbyKeysById.put(keyId(key), key));
  }

  /**
   * @param lobbyKeys One or more keys as text (see {@link Ed25519}), separated by commas.
   * @throws IllegalArgumentException If any of them is not a public key.
   */
  public static JoinPassVerifier parse(final String lobbyKeys) {
    return new JoinPassVerifier(
        Arrays.stream(lobbyKeys.split(",", -1)).map(Ed25519::parsePublicKey).toList());
  }

  /** Returns the pass if the lobby signed it and it can still be used to join. */
  public Optional<JoinPass> verifyForJoining(final String signedPass, final Instant now) {
    return verify(signedPass).filter(pass -> !pass.isExpired(now));
  }

  /**
   * Returns the pass if the lobby signed it, even if it has expired. This is the check for the pass
   * of a member who joined earlier: a game can outlast its passes.
   */
  public Optional<JoinPass> verify(final String signedPass) {
    final String[] parts = signedPass.split("\\.", -1);
    if (parts.length != 3 || !lobbyKeysById.containsKey(parts[0])) {
      return Optional.empty();
    }
    final String signedPart = parts[0] + "." + parts[1];
    final boolean genuine =
        decode(parts[2])
            .filter(
                signature ->
                    Ed25519.verify(
                        lobbyKeysById.get(parts[0]),
                        signedPart.getBytes(StandardCharsets.UTF_8),
                        signature))
            .isPresent();
    return genuine
        ? decode(parts[1])
            .map(json -> GSON.fromJson(new String(json, StandardCharsets.UTF_8), JoinPass.class))
        : Optional.empty();
  }

  /** Derived from the key, so that nobody has to hand out IDs or keep them in step with keys. */
  static String keyId(final PublicKey key) {
    try {
      final byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.getEncoded());
      return HexFormat.of().formatHex(hash, 0, 8);
    } catch (final GeneralSecurityException e) {
      throw new IllegalStateException("Every Java platform must support SHA-256", e);
    }
  }

  private static Optional<byte[]> decode(final String text) {
    try {
      return Optional.of(Base64.getUrlDecoder().decode(text));
    } catch (final IllegalArgumentException e) {
      return Optional.empty();
    }
  }
}
