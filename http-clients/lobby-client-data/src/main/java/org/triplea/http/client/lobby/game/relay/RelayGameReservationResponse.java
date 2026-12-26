package org.triplea.http.client.lobby.game.relay;

import java.util.List;
import javax.annotation.Nullable;
import lombok.Builder;

/**
 * Answers a {@link RelayGameReservationRequest}. All but the result is null unless the result is
 * {@link Result#RESERVED}.
 *
 * @param relayUri The websocket address of the relay to connect to.
 * @param hostPass Shown to the relay to join the game as its host.
 * @param hostApiKey Authorizes the calls to the lobby that list the game and keep it listed.
 * @param lobbyPublicKeys The keys that passes may be signed with, to check those of other players.
 */
@Builder
public record RelayGameReservationResponse(
    Result result,
    @Nullable String gameId,
    @Nullable String relayUri,
    @Nullable String hostPass,
    @Nullable String hostApiKey,
    @Nullable List<String> lobbyPublicKeys) {

  public enum Result {
    RESERVED,
    /** No relay has room; the player can still host without one. */
    NO_RELAY_AVAILABLE,
    /** The player already hosts, or has reserved, as many games as allowed. */
    TOO_MANY_GAMES
  }
}
