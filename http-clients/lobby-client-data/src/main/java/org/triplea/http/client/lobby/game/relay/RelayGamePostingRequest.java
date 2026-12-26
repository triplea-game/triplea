package org.triplea.http.client.lobby.game.relay;

import java.util.Collection;
import lombok.Builder;
import org.triplea.http.client.lobby.game.lobby.watcher.LobbyGame;

/**
 * Lists a reserved game in the lobby, so that others can join it. Sent again if the lobby no longer
 * lists the game, eg: after a lobby restart; the game keeps its ID.
 *
 * @param lobbyGame The lobby itself fills in the host's name and address, and whether there is a
 *     password.
 */
@Builder
public record RelayGamePostingRequest(
    String gameId, LobbyGame lobbyGame, Collection<String> playerNames) {}
