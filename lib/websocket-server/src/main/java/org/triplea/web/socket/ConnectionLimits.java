package org.triplea.web.socket;

import java.time.Duration;
import lombok.Builder;

/**
 * What a {@link StandaloneWebsocketServer} allows its clients. A connection counts as a stranger
 * until the application calls {@link WebSocketSession#admit()}. A client is all that share an
 * address, see {@link ClientNetwork}.
 *
 * @param maxConnections Connections at one time, strangers included.
 * @param maxConnectionsPerClient Connections at one time from one client, strangers included.
 * @param maxStrangers Strangers at one time. This keeps the rest of the connections free for those
 *     who get admitted.
 * @param maxStrangersPerClient Strangers at one time from one client.
 * @param maxStrangerMessageBytes The largest message accepted from a stranger.
 * @param admissionTimeout How long a connection may stay open without being admitted.
 */
@Builder(toBuilder = true)
public record ConnectionLimits(
    int maxConnections,
    int maxConnectionsPerClient,
    int maxStrangers,
    int maxStrangersPerClient,
    int maxStrangerMessageBytes,
    Duration admissionTimeout) {}
