package org.triplea.http.client.lobby.game.relay;

import javax.annotation.Nullable;
import lombok.Builder;

/**
 * Sent by a player who wants to join a game that runs over a relay server.
 *
 * @param playerPublicKey The Ed25519 key that the player made, as Base64 of its DER encoding.
 * @param playerKeyProof Shows that the player owns the key, see {@link PlayerKeyProof}.
 * @param password Null or empty if the game has none.
 */
@Builder
public record RelayGameJoinRequest(
    String gameId, String playerPublicKey, String playerKeyProof, @Nullable String password) {}
