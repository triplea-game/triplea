package org.triplea.http.client.lobby.game.relay;

import javax.annotation.Nullable;
import lombok.Builder;

/**
 * Sent by a player who wants to host a game on a relay server.
 *
 * @param playerPublicKey The Ed25519 key that the player made, as Base64 of its DER encoding.
 * @param playerKeyProof Shows that the player owns the key, see {@link PlayerKeyProof}.
 * @param password What others need to join the game; null or empty for none.
 */
@Builder
public record RelayGameReservationRequest(
    String playerPublicKey, String playerKeyProof, @Nullable String password) {}
