package org.triplea.http.client.lobby.game.relay;

import java.util.List;
import javax.annotation.Nullable;
import lombok.Builder;

/**
 * Answers a {@link RelayGameJoinRequest}. All but the result is null unless the result is {@link
 * Result#ADMITTED}.
 *
 * @param relayUri The websocket address of the relay to connect to.
 * @param playerPass Shown to the relay to join the game.
 * @param lobbyPublicKeys The keys that passes may be signed with, to check those of other players.
 */
@Builder
public record RelayGameJoinResponse(
    Result result,
    @Nullable String relayUri,
    @Nullable String playerPass,
    @Nullable List<String> lobbyPublicKeys) {

  public enum Result {
    ADMITTED,
    GAME_NOT_FOUND,
    WRONG_PASSWORD,
    /** Too many wrong passwords; the player has to wait before trying again. */
    TOO_MANY_ATTEMPTS
  }
}
