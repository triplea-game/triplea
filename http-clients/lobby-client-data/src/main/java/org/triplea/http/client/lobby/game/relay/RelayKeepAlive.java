package org.triplea.http.client.lobby.game.relay;

import lombok.Builder;

/**
 * Sent by a relay server to the lobby when it starts, and then more often than every {@link
 * org.triplea.http.client.lobby.LobbyConstants#KEEP_ALIVE_SECONDS}. The first one registers the
 * relay, so it also registers by itself after a lobby restart.
 *
 * @param relayUri The websocket address at which players reach the relay, eg: {@code
 *     wss://relay.example.org/relay}.
 * @param gameCount How many games the relay carries now.
 * @param capacity How many games it can carry.
 * @param draining True to get no new games, eg: before an update. Current games go on.
 */
@Builder
public record RelayKeepAlive(String relayUri, int gameCount, int capacity, boolean draining) {}
