package games.strategy.net;

import static com.google.common.base.Preconditions.checkNotNull;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import games.strategy.engine.framework.GameRunner;
import games.strategy.engine.framework.startup.mc.messages.ModeratorPromoted;
import games.strategy.net.nio.NioSocket;
import games.strategy.net.nio.NioSocketListener;
import games.strategy.net.nio.QuarantineConversation;
import games.strategy.net.nio.ServerQuarantineConversation;
import java.io.IOException;
import java.io.Serializable;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.time.Duration;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.annotation.Nullable;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.triplea.domain.data.UserName;
import org.triplea.http.client.web.socket.client.connections.GameToLobbyConnection;
import org.triplea.java.IpAddressParser;
import org.triplea.java.ThreadRunner;

/** A Messenger that can have many clients connected to it. */
@Slf4j
public class ServerMessenger implements IServerMessenger, NioSocketListener {
  public final Object newNodeLock = new Object();

  private final Selector acceptorSelector;
  private final ServerSocketChannel socketChannel;
  private final Node node;
  private boolean shutdown = false;
  private final NioSocket nioSocket;
  private final List<IMessageListener> listeners = new CopyOnWriteArrayList<>();
  private final List<IConnectionChangeListener> connectionListeners = new CopyOnWriteArrayList<>();
  private boolean acceptNewConnection = false;

  @Getter(onMethod_ = {@Override})
  @Setter(onMethod_ = {@Override})
  private ILoginValidator loginValidator;

  // all our nodes
  private final Map<INode, SocketChannel> nodeToChannel = new ConcurrentHashMap<>();
  private final Map<SocketChannel, INode> channelToNode = new ConcurrentHashMap<>();
  // list that keeps track of the order in which nodes have joined. Nodes are removed as they leave
  private final List<INode> nodeJoinOrder = new CopyOnWriteArrayList<>();

  private final Map<UserName, String> cachedMacAddresses = new ConcurrentHashMap<>();
  private final Set<String> miniBannedIpAddresses = new ConcurrentSkipListSet<>();
  // names, because players in one household share an IP
  private final Set<String> mutedPlayers = new ConcurrentSkipListSet<>();
  private final Set<String> lobbyBannedIpAddresses = new ConcurrentSkipListSet<>();

  /** Addresses the lobby is not asked about again for now. It reports new bans on its own. */
  private final Cache<String, Boolean> recentlyNotBanned =
      Caffeine.newBuilder().expireAfterWrite(Duration.ofMinutes(1)).build();

  /**
   * Banned addresses the lobby is not asked about again for now. Others can't connect while it is
   * asked, so a banned player who keeps connecting would lock them out. Short, because the lobby
   * doesn't report when a ban ends.
   */
  private final Cache<String, Boolean> recentlyBanned =
      Caffeine.newBuilder().expireAfterWrite(Duration.ofSeconds(5)).build();

  @Setter @Nullable private GameToLobbyConnection gameToLobbyConnection;

  public ServerMessenger(
      final String name, final int port, final IObjectStreamFactory objectStreamFactory)
      throws IOException {
    socketChannel = ServerSocketChannel.open();
    socketChannel.configureBlocking(false);
    socketChannel.socket().setReuseAddress(true);
    socketChannel.socket().bind(new InetSocketAddress(port), 10);
    final int boundPort = socketChannel.socket().getLocalPort();
    nioSocket = new NioSocket(objectStreamFactory, this);
    acceptorSelector = Selector.open();
    node = new Node(name, IpFinder.findInetAddress(), boundPort);
    nodeJoinOrder.add(node);
    ThreadRunner.runInNewThread(new ConnectionHandler());
  }

  @Override
  public void addMessageListener(final IMessageListener listener) {
    listeners.add(listener);
  }

  @Override
  public Set<INode> getNodes() {
    final Set<INode> nodes = new HashSet<>(nodeToChannel.keySet());
    nodes.add(node);
    return nodes;
  }

  @Override
  public synchronized void shutDown() {
    if (!shutdown) {
      shutdown = true;
      nioSocket.shutDown();
      try {
        socketChannel.close();
      } catch (final Exception e) {
        // ignore
      }
      if (acceptorSelector != null) {
        acceptorSelector.wakeup();
      }
    }
  }

  @Override
  public boolean isConnected() {
    return !shutdown;
  }

  @Override
  public void send(final Serializable msg, final INode to) {
    if (to.equals(node)) {
      // EG: a player who hosts bans somebody from the chat, there is no socket to ourselves
      notifyListeners(new MessageHeader(to, node, msg));
      return;
    }
    prepareSend(msg, to).run();
  }

  @Override
  public Runnable prepareSend(final Serializable msg, final INode to) {
    if (shutdown) {
      return () -> {};
    }
    final SocketChannel socketChannel = nodeToChannel.get(to);
    // the socket was removed
    if (socketChannel == null) {
      // the socket has not been added yet
      return () -> {};
    }
    return nioSocket.prepareSend(socketChannel, new MessageHeader(to, node, msg));
  }

  @Override
  public @Nullable String getPlayerMac(final UserName name) {
    return cachedMacAddresses.get(name);
  }

  /**
   * Invoked when the node with the specified unique name has successfully logged in. Note that
   * {@code uniquePlayerName} is the node name and may not be identical to the name of the player
   * associated with the node
   */
  public void notifyPlayerLogin(final UserName uniqueUserName, final String mac) {
    cachedMacAddresses.put(uniqueUserName, mac);
  }

  private void notifyPlayerRemoval(final INode node) {
    cachedMacAddresses.remove(node.getPlayerUserName());
  }

  @Override
  public void messageReceived(final MessageHeader msg, final SocketChannel channel) {
    final INode expectedReceive = channelToNode.get(channel);
    if (!expectedReceive.equals(msg.getFrom())) {
      throw new IllegalStateException("Expected: " + expectedReceive + " not: " + msg.getFrom());
    }

    // Clients only talk to the host. What is for others, eg: a chat line, is a call that the hub
    // passes on
    if (msg.isAddressedTo(node)) {
      notifyListeners(msg);
    } else {
      log.info("Dropped a message of {} that is not for the host", expectedReceive.getName());
    }
  }

  @Override
  public boolean isPlayerBanned(final String ip, final String mac) {
    if (IpAddressParser.fromString(ip).isAnyLocalAddress()) {
      return false;
    }

    return miniBannedIpAddresses.contains(ip) || lobbyBannedIpAddresses.contains(ip);
  }

  /**
   * Asks the lobby whether the player is banned and keeps the answer for {@link #isPlayerBanned}.
   * The lobby can take many seconds to answer, so this runs on the thread that accepts connections:
   * the thread that checks logins also reads all game messages.
   *
   * @return false if the lobby gave no answer.
   */
  private boolean updateLobbyBan(final SocketChannel channel) {
    try {
      final String ip = channel.socket().getInetAddress().getHostAddress();
      if (gameToLobbyConnection == null
          || recentlyNotBanned.getIfPresent(ip) != null
          || recentlyBanned.getIfPresent(ip) != null) {
        return true;
      }
      final boolean wasBanned = lobbyBannedIpAddresses.contains(ip);
      if (gameToLobbyConnection.isPlayerBanned(ip)) {
        lobbyBannedIpAddresses.add(ip);
        recentlyBanned.put(ip, true);
      } else {
        // keeps a ban that the lobby reported while it was being asked
        if (wasBanned) {
          lobbyBannedIpAddresses.remove(ip);
        }
        recentlyNotBanned.put(ip, true);
      }
      return true;
    } catch (final RuntimeException e) {
      log.error("Could not ask the lobby whether a player is banned", e);
      return false;
    }
  }

  /** Refuses logins from an address the lobby has just banned. */
  public void addLobbyBan(final InetAddress ip) {
    lobbyBannedIpAddresses.add(ip.getHostAddress());
  }

  @Override
  public void banPlayer(final String ip, final String mac) {
    miniBannedIpAddresses.add(ip);
  }

  /** Bans & disconnects a player. */
  public void banPlayer(String playerName) {
    getNodes().stream()
        .filter(n -> n.getName().equals(playerName))
        .findAny()
        .ifPresent(
            nodeToBan -> {
              miniBannedIpAddresses.add(nodeToBan.getIpAddress());
              removeConnection(nodeToBan);
            });
  }

  @Override
  public boolean isMuted(final INode node) {
    return mutedPlayers.contains(node.getName());
  }

  /**
   * Mutes a player, or lets them talk again if they are muted.
   *
   * @return True if the player is muted now, empty if there is no such player or it is a moderator.
   */
  public Optional<Boolean> toggleMute(final String playerName) {
    return getNodes().stream()
        .filter(n -> n.getName().equals(playerName) && !isModerator(n))
        .findAny()
        .map(n -> !mutedPlayers.remove(playerName) && mutedPlayers.add(playerName));
  }

  private void notifyListeners(final MessageHeader msg) {
    for (final IMessageListener listener : listeners) {
      listener.messageReceived(msg.getMessage(), msg.getFrom());
    }
  }

  @Override
  public void addConnectionChangeListener(final IConnectionChangeListener listener) {
    connectionListeners.add(listener);
  }

  @Override
  public void removeConnectionChangeListener(final IConnectionChangeListener listener) {
    connectionListeners.remove(listener);
  }

  private void notifyConnectionsChanged(final boolean added, final INode node) {
    for (final IConnectionChangeListener listener : connectionListeners) {
      if (added) {
        listener.connectionAdded(node);
      } else {
        listener.connectionRemoved(node);
      }
    }
  }

  @Override
  public void setAcceptNewConnections(final boolean accept) {
    acceptNewConnection = accept;
  }

  @Override
  public INode getLocalNode() {
    return node;
  }

  private class ConnectionHandler implements Runnable {
    @Override
    public void run() {
      try {
        socketChannel.register(acceptorSelector, SelectionKey.OP_ACCEPT);
      } catch (final ClosedChannelException e) {
        log.error("socket closed", e);
        shutDown();
      }
      while (!shutdown) {
        try {
          acceptorSelector.select();
        } catch (final IOException e) {
          log.error("Could not accept on server", e);
          shutDown();
        }
        if (shutdown) {
          continue;
        }
        final Set<SelectionKey> keys = acceptorSelector.selectedKeys();
        final Iterator<SelectionKey> iter = keys.iterator();
        while (iter.hasNext()) {
          final SelectionKey key = iter.next();
          iter.remove();
          if (key.isAcceptable() && key.isValid()) {
            final ServerSocketChannel serverSocketChannel = (ServerSocketChannel) key.channel();
            // Accept the connection and make it non-blocking
            SocketChannel socketChannel = null;
            try {
              socketChannel = serverSocketChannel.accept();
              if (socketChannel == null) {
                continue;
              }
              socketChannel.configureBlocking(false);
              socketChannel.socket().setKeepAlive(true);
              socketChannel.socket().setTcpNoDelay(true);
            } catch (final IOException e) {
              log.error("Could not accept channel", e);
              try {
                if (socketChannel != null) {
                  socketChannel.close();
                }
              } catch (final IOException e2) {
                log.error("Could not close channel", e2);
              }
              continue;
            }
            if (!acceptNewConnection || !updateLobbyBan(socketChannel)) {
              try {
                socketChannel.close();
              } catch (final IOException e) {
                log.error("Could not close channel", e);
              }
              continue;
            }
            final ServerQuarantineConversation conversation =
                new ServerQuarantineConversation(
                    loginValidator, socketChannel, nioSocket, ServerMessenger.this);
            nioSocket.add(socketChannel, conversation);
          } else if (!key.isValid()) {
            key.cancel();
          }
        }
      }
    }
  }

  @Override
  public boolean isServer() {
    return true;
  }

  @Override
  public boolean isModerator(INode node) {
    return getModerators().stream()
        .anyMatch(
            moderator -> moderator.equals(node) && moderator.getName().equals(node.getName()));
  }

  /**
   * Moderator is the first person to join, which is the host player. In 'headless' case, it is the
   * host player plus the next 'oldest' player.
   */
  private List<INode> getModerators() {
    return nodeJoinOrder.stream().limit(2).toList();
  }

  /** Disconnects a player by player name. */
  public void removeConnection(String playerName) {
    getNodes().stream()
        .filter(n -> n.getName().equals(playerName))
        .findAny()
        .ifPresent(this::removeConnection);
  }

  @Override
  public void removeConnection(final INode nodeToRemove) {
    if (nodeToRemove.equals(this.node)) {
      throw new IllegalArgumentException("Can't remove yourself!");
    }
    notifyPlayerRemoval(nodeToRemove);
    final SocketChannel channel = nodeToChannel.remove(nodeToRemove);
    if (channel == null) {
      log.warn("Could not find node to remove: {}", nodeToRemove);
      return;
    }
    channelToNode.remove(channel);
    nioSocket.close(channel);

    boolean removingModerator = getModerators().contains(nodeToRemove);
    nodeJoinOrder.remove(nodeToRemove);
    if (removingModerator) {
      // The next group of players must not be stuck with the choices of a host who has left.
      miniBannedIpAddresses.clear();
      mutedPlayers.clear();
      INode newModerator = getModerators().getLast();

      nodeToChannel
          .keySet()
          .forEach(node -> send(new ModeratorPromoted(newModerator.getName()), node));
    }

    notifyConnectionsChanged(false, nodeToRemove);
    log.info("Connection removed: {}", nodeToRemove);
  }

  @Override
  public INode getServerNode() {
    return node;
  }

  @Override
  public void socketError(final SocketChannel channel, final Exception error) {
    checkNotNull(channel);

    // already closed, don't report it again
    final INode node = channelToNode.get(channel);
    if (node != null) {
      removeConnection(node);
    }
  }

  @Override
  public void socketUnquarantined(
      final SocketChannel channel, final QuarantineConversation conversation) {
    final ServerQuarantineConversation con = (ServerQuarantineConversation) conversation;
    final INode remote =
        new Node(
            con.getRemoteName(), (InetSocketAddress) channel.socket().getRemoteSocketAddress());
    synchronized (newNodeLock) {
      nodeToChannel.put(remote, channel);
    }
    channelToNode.put(channel, remote);
    // only keep track of join order if the game is headless. If game is not headless,
    // then it will end when the host leaves (and so we won't need to worry about
    // promoting a next moderator).
    if (GameRunner.headless()) {
      nodeJoinOrder.add(remote);
    }
    notifyConnectionsChanged(true, remote);

    log.info("Connection added to: {}", remote);
    // The player can leave while the login is handled. The reader then found nobody to remove, and
    // nothing else reports this connection again.
    if (!channel.isOpen()) {
      socketError(channel, new ClosedChannelException());
    }
  }
}
