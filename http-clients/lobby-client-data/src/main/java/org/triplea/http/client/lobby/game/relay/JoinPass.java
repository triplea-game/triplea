package org.triplea.http.client.lobby.game.relay;

import java.time.Instant;
import lombok.Builder;

/**
 * The lobby's word that a player may join a game on a relay server. {@link JoinPassSigner} turns it
 * into the text that is sent, and {@link JoinPassVerifier} back.
 *
 * @param host Whether the player hosts the game, and so may boot and ban in it.
 * @param playerPublicKey A key that the player made, as text (see {@link Ed25519}). The pass is of
 *     use only to someone who can sign with the private key that belongs to it.
 */
@Builder
public record JoinPass(
    String gameId,
    String playerName,
    boolean host,
    String playerPublicKey,
    long issuedAtEpochSecond,
    long expiresAtEpochSecond) {

  public boolean isExpired(final Instant now) {
    return now.getEpochSecond() >= expiresAtEpochSecond;
  }
}
