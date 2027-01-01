package org.triplea.web.socket;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.net.InetAddresses;
import java.io.IOException;
import java.net.InetAddress;
import java.net.StandardSocketOptions;
import java.nio.channels.SelectionKey;
import java.nio.channels.SocketChannel;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.java_websocket.WebSocketAdapter;
import org.java_websocket.WebSocketImpl;
import org.java_websocket.drafts.Draft;
import org.java_websocket.exceptions.InvalidDataException;
import org.java_websocket.framing.CloseFrame;
import org.java_websocket.server.DefaultWebSocketServerFactory;

/** Refuses connections beyond the {@link ConnectionLimits}. */
@Slf4j
@RequiredArgsConstructor
class ConnectionAcceptor extends DefaultWebSocketServerFactory {
  private static final int SEND_BUFFER_BYTES = 256 * 1024;

  private final LimitedLog clientLog = new LimitedLog(ConnectionAcceptor.class);

  private final ConnectionLimits limits;
  private final Set<InetAddress> trustedProxies;
  private final MemoryBudget memoryBudget;

  /** All that are open, the oldest first. */
  private final Set<ServerConnection> connections = new LinkedHashSet<>();

  @Override
  public WebSocketImpl createWebSocket(final WebSocketAdapter adapter, final List<Draft> drafts) {
    return new ServerConnection(adapter, drafts, limits, memoryBudget, this::remove);
  }

  private synchronized void remove(final ServerConnection connection) {
    connections.remove(connection);
  }

  /** Returns those that are open now. Closing one takes its own lock first, and then ours. */
  synchronized List<ServerConnection> getConnections() {
    return List.copyOf(connections);
  }

  /** Called once for each connection, as soon as it is accepted. */
  @Override
  public synchronized SocketChannel wrapChannel(
      final SocketChannel channel, final SelectionKey key) {
    final ServerConnection connection = (ServerConnection) key.attachment();
    connection.setPeer(channel.socket());
    final InetAddress address = connection.getClientAddress();
    // Each connection of a proxy can be for another client, so 'identifyClient' checks those once
    // the client is known. A stranger can't use that to hold connections without a handshake, since
    // a proxy connects to us only when it has received one.
    final boolean clientHasTooMany =
        !trustedProxies.contains(address) && hasTooMany(address, connections, limits);
    final boolean isFull = isFull();
    final Optional<ServerConnection> oldestStranger =
        connections.stream().filter(ServerConnection::isStranger).findFirst();
    try {
      if (clientHasTooMany || (isFull && oldestStranger.isEmpty())) {
        clientLog.info("Refusing a connection from {}: too many", address);
        channel.close();
        return channel;
      }
      if (isFull) {
        // Refusing the newcomer instead would let strangers from many addresses keep everybody out.
        // Whoever means to join does so at once, so the oldest one is the least likely to.
        drop(oldestStranger.get());
      }
      connections.add(connection);
      // Left alone, the system may grow the buffer until a pong waits a minute behind its data.
      channel.setOption(StandardSocketOptions.SO_SNDBUF, SEND_BUFFER_BYTES);
    } catch (final IOException e) {
      log.debug("Connection closed as soon as it opened", e);
    }
    return channel;
  }

  @VisibleForTesting
  static boolean hasTooMany(
      final InetAddress address,
      final Collection<ServerConnection> connections,
      final ConnectionLimits limits) {
    final InetAddress client = ClientNetwork.of(address);
    final List<ServerConnection> current =
        connections.stream()
            .filter(connection -> ClientNetwork.of(connection.getClientAddress()).equals(client))
            .toList();
    return current.size() >= limits.maxConnectionsPerClient()
        || current.stream().filter(ServerConnection::isStranger).count()
            >= limits.maxStrangersPerClient();
  }

  private boolean isFull() {
    return connections.size() >= limits.maxConnections()
        || connections.stream().filter(ServerConnection::isStranger).count()
            >= limits.maxStrangers();
  }

  private void drop(final ServerConnection connection) {
    connections.remove(connection);
    clientLog.info("Dropping a connection from {} to make room", connection.getClientAddress());
    // Closing takes the connection's lock, and then ours.
    Thread.startVirtualThread(
        () -> connection.closeConnection(CloseFrame.POLICY_VALIDATION, "Too many connections"));
  }

  /**
   * Called with each handshake, to learn whom a trusted proxy opened the connection for.
   *
   * @throws InvalidDataException If the connection is to be refused.
   */
  synchronized void identifyClient(final ServerConnection connection, final String forwardedFor)
      throws InvalidDataException {
    final InetAddress proxy = connection.getClientAddress();
    if (!trustedProxies.contains(proxy)) {
      return;
    }
    final String client = forwardedFor.substring(forwardedFor.lastIndexOf(',') + 1).trim();
    if (!InetAddresses.isInetAddress(client)) {
      // Taking the proxy's address instead would let one ban or limit hit all of its clients.
      log.warn("Refusing a connection: proxy {} sent no client address: '{}'", proxy, client);
      throw new InvalidDataException(CloseFrame.POLICY_VALIDATION, "No client address");
    }
    final InetAddress address = InetAddresses.forString(client);
    if (hasTooMany(address, connections, limits)) {
      clientLog.info("Refusing a connection from {}: too many", address);
      throw new InvalidDataException(CloseFrame.POLICY_VALIDATION, "Too many connections");
    }
    connection.setProxiedClient(address);
  }
}
