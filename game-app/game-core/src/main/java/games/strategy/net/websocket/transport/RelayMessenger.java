package games.strategy.net.websocket.transport;

import com.google.gson.Gson;
import games.strategy.net.IConnectionChangeListener;
import games.strategy.net.IMessageListener;
import games.strategy.net.IMessenger;
import games.strategy.net.IMessengerErrorListener;
import games.strategy.net.INode;
import games.strategy.net.IObjectStreamFactory;
import games.strategy.net.MessageHeader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.net.URI;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import lombok.extern.slf4j.Slf4j;
import org.triplea.game.server.relay.GameRelayEnvelope;
import org.triplea.game.server.relay.RelayControl.BootPayload;
import org.triplea.game.server.relay.RelayControl.JoinPayload;
import org.triplea.game.server.relay.RelayControl.MemberInfo;
import org.triplea.game.server.relay.RelayControl.MemberLeftPayload;
import org.triplea.game.server.relay.RelayControl.WelcomePayload;
import org.triplea.http.client.web.socket.GenericWebSocketClient;
import org.triplea.java.StringUtils;

/**
 * Behaviour shared by the host's and the clients' relay messengers. Both dial out to a {@code
 * GameRelayServer} and exchange {@link GameRelayEnvelope}s with it.
 *
 * <p>Game messages are serialized with the given {@link IObjectStreamFactory}, as on the socket
 * messengers, and base64-encoded into {@link GameRelayEnvelope#payload()}, which the relay does not
 * read.
 *
 * <p>With {@link RelayCredentials}, a {@link SignedRelaySession} checks the members and what they
 * send before this class hears of them. Without, in direct and LAN games, the relay runs in the
 * host's process, and its word is taken for it.
 *
 * <p>Inbound messages are handled in order on the websocket's reader thread, which must not be
 * blocked: replies to pings are read there too, and the connection is dropped if one is late.
 */
@Slf4j
abstract class RelayMessenger implements IMessenger {
  private static final Gson GSON = new Gson();
  private static final long HANDSHAKE_TIMEOUT_SECONDS = 20;

  /** Leaves time for the host to answer too, which may first have to finish sending a save. */
  private static final long SIGNED_HANDSHAKE_TIMEOUT_SECONDS = 60;

  private final GenericWebSocketClient client;
  private final String gameId;

  /** Null if players join without passes. */
  @Nullable private final SignedRelaySession signedSession;

  private final IObjectStreamFactory objectStreamFactory;

  /** Released when the relay admits us, or when joining fails and 'handshakeError' is set. */
  private final CountDownLatch handshakeLatch = new CountDownLatch(1);

  private final AtomicReference<String> handshakeError = new AtomicReference<>();

  private final List<IMessageListener> messageListeners = new CopyOnWriteArrayList<>();
  private final List<IConnectionChangeListener> connectionChangeListeners =
      new CopyOnWriteArrayList<>();
  private final List<IMessengerErrorListener> errorListeners = new CopyOnWriteArrayList<>();

  /**
   * Runs connection change listeners, in order. They can block for many seconds (eg: the host saves
   * and stops the game when a player drops), so they stay off the reader thread.
   */
  private final ExecutorService connectionChangeExecutor =
      Executors.newSingleThreadExecutor(
          Thread.ofVirtual().name("relay-connection-changes").factory());

  private final Map<String, INode> nodeIdToNode = new ConcurrentHashMap<>();
  private final Map<INode, String> nodeToNodeId = new ConcurrentHashMap<>();

  private volatile String localNodeId;
  private volatile INode localNode;
  private volatile INode serverNode;
  private final AtomicBoolean shutDown = new AtomicBoolean(false);

  RelayMessenger(
      final URI relayUri,
      final String gameId,
      final String playerName,
      final IObjectStreamFactory objectStreamFactory)
      throws IOException {
    this(relayUri, gameId, new JoinPayload(playerName), null, objectStreamFactory);
  }

  /** Joins the game that the pass is for, and signs all messages. */
  RelayMessenger(
      final URI relayUri,
      final RelayCredentials credentials,
      final IObjectStreamFactory objectStreamFactory)
      throws IOException {
    this(
        relayUri,
        credentials.getPass().gameId(),
        new JoinPayload(null, credentials.getSignedPass()),
        credentials,
        objectStreamFactory);
  }

  private RelayMessenger(
      final URI relayUri,
      final String gameId,
      final JoinPayload join,
      @Nullable final RelayCredentials credentials,
      final IObjectStreamFactory objectStreamFactory)
      throws IOException {
    if (credentials != null && credentials.getPass().host() != isServer()) {
      throw new IllegalArgumentException("Hosting takes a host's pass, and joining a guest's");
    }
    signedSession =
        credentials == null ? null : new SignedRelaySession(credentials, new SessionEvents());
    this.gameId = gameId;
    this.objectStreamFactory = objectStreamFactory;
    client =
        GenericWebSocketClient.builder()
            .websocketUri(relayUri)
            .errorHandler(this::onConnectionLost)
            .headers(Map.of())
            // The relay forgets a node when it disconnects, so a new connection cannot resume the
            // game.
            .terminateWhenLost(true)
            .build();
    client.addListener(GameRelayEnvelope.TYPE, this::onEnvelope);
    client.addConnectionTerminatedListener(
        reason ->
            onConnectionLost(reason.isBlank() ? "Connection to the game relay was lost" : reason));
    client.connect();
    sendToRelay(null, GameRelayEnvelope.TYPE_JOIN, GSON.toJson(join));
    awaitHandshake();
  }

  private void awaitHandshake() throws IOException {
    final long timeoutSeconds =
        signedSession == null ? HANDSHAKE_TIMEOUT_SECONDS : SIGNED_HANDSHAKE_TIMEOUT_SECONDS;
    try {
      if (!handshakeLatch.await(timeoutSeconds, TimeUnit.SECONDS)) {
        handshakeError.compareAndSet(null, "timed out waiting to join the game");
      }
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      handshakeError.compareAndSet(null, "interrupted while joining the game");
    }
    final String error = handshakeError.get();
    if (error != null) {
      shutDown();
      throw new IOException("Failed to connect to game relay: " + error);
    }
  }

  /**
   * Handles any end of the connection that this node did not ask for. Fails fast, as the socket
   * messengers do: error listeners release callers that would otherwise wait forever for a reply.
   *
   * @param text The reason, for the player. The relay may have written it, so only a short line of
   *     it is used.
   */
  private void onConnectionLost(final String text) {
    final String reason = StringUtils.truncate(text, 200).replaceAll("\\p{Cntrl}+", " ");
    if (handshakeLatch.getCount() > 0) {
      handshakeError.compareAndSet(null, reason);
      handshakeLatch.countDown();
      return;
    }
    if (!shutDown.compareAndSet(false, true)) {
      return;
    }
    // First, because a listener can wait for the player to close a dialog.
    client.shutdown();
    // A host has no error listeners; without this, its player would not learn of the failure.
    if (errorListeners.isEmpty()) {
      log.warn("Lost the connection to the game relay: {}", reason);
    }
    final IOException cause = new IOException(reason);
    errorListeners.forEach(listener -> listener.messengerInvalid(cause));
    // Every other node was reachable only through the relay. The host saves and ends its game when
    // it hears that a player is gone, and stops waiting for that player's replies.
    nodeIdToNode.keySet().stream()
        .filter(nodeId -> !nodeId.equals(localNodeId))
        .forEach(this::removeNode);
    releaseResources();
  }

  private void onEnvelope(final GameRelayEnvelope envelope) {
    try {
      if (signedSession != null) {
        signedSession.onEnvelope(envelope);
        return;
      }
      switch (envelope.type()) {
        case GameRelayEnvelope.TYPE_WELCOME -> onWelcome(envelope);
        case GameRelayEnvelope.TYPE_MEMBER_JOINED -> onMemberJoined(envelope);
        case GameRelayEnvelope.TYPE_MEMBER_LEFT -> onMemberLeft(envelope);
        case GameRelayEnvelope.TYPE_GAME -> onGame(envelope);
        default -> log.info("Ignoring unexpected relay envelope type: {}", envelope.type());
      }
    } catch (final RuntimeException e) {
      log.error("Error handling relay envelope of type {}", envelope.type(), e);
    }
  }

  private void onWelcome(final GameRelayEnvelope envelope) {
    final WelcomePayload welcome = GSON.fromJson(envelope.payload(), WelcomePayload.class);
    // The relay makes the first node to join the host, whoever that is.
    if (welcome.host() != isServer()) {
      onConnectionLost(
          isServer() ? "a game is already hosted there" : "no game is being hosted there");
      return;
    }
    for (final MemberInfo member : welcome.members()) {
      register(member.nodeId(), member.name());
    }
    localNodeId = welcome.nodeId();
    localNode = nodeIdToNode.get(localNodeId);
    // Members are in join order, so the host is first.
    serverNode = nodeIdToNode.get(welcome.members().get(0).nodeId());
    handshakeLatch.countDown();
  }

  private void onMemberJoined(final GameRelayEnvelope envelope) {
    final MemberInfo joined = GSON.fromJson(envelope.payload(), MemberInfo.class);
    final INode node = register(joined.nodeId(), joined.name());
    notifyConnectionChanged(listener -> listener.connectionAdded(node));
  }

  private void onMemberLeft(final GameRelayEnvelope envelope) {
    final MemberLeftPayload left = GSON.fromJson(envelope.payload(), MemberLeftPayload.class);
    removeNode(left.nodeId());
  }

  private void removeNode(final String nodeId) {
    final INode node = nodeIdToNode.remove(nodeId);
    if (node != null) {
      nodeToNodeId.remove(node);
      notifyConnectionChanged(listener -> listener.connectionRemoved(node));
    }
  }

  private void onGame(final GameRelayEnvelope envelope) {
    if (envelope.from() != null) {
      deliver(envelope.from(), envelope.payload());
    }
  }

  private void deliver(final String fromNodeId, @Nullable final String payload) {
    // The message header also names a sender, but it is written by the peer and can be forged.
    final INode sender = nodeIdToNode.get(fromNodeId);
    if (sender == null) {
      return;
    }
    // The relay passes on what a client addresses to another one, but clients only talk to the host
    if (!isServer() && !sender.equals(serverNode)) {
      log.info("Dropped a message of {}, who is not the host", sender.getName());
      return;
    }
    final MessageHeader header = deserialize(payload);
    if (header == null) {
      return;
    }
    for (final IMessageListener listener : messageListeners) {
      listener.messageReceived(header.getMessage(), sender);
    }
  }

  private INode register(final String nodeId, final String name) {
    final INode node = RelayNodeIdentity.toNode(nodeId, name);
    register(nodeId, node);
    return node;
  }

  private void register(final String nodeId, final INode node) {
    nodeIdToNode.put(nodeId, node);
    nodeToNodeId.put(node, nodeId);
  }

  /** What a {@link #signedSession} reports, after it has checked it. */
  private class SessionEvents implements SignedRelaySession.Events {
    @Override
    public void sendToRelay(final GameRelayEnvelope envelope) {
      RelayMessenger.this.sendToRelay(envelope);
    }

    @Override
    public void joined(final String nodeId, final INode node) {
      register(nodeId, node);
      localNodeId = nodeId;
      localNode = node;
    }

    @Override
    public void memberAdded(final String nodeId, final INode node) {
      register(nodeId, node);
      notifyConnectionChanged(listener -> listener.connectionAdded(node));
    }

    @Override
    public void memberRemoved(final String nodeId) {
      removeNode(nodeId);
    }

    @Override
    public void hostFound(final INode host) {
      serverNode = host;
      handshakeLatch.countDown();
    }

    @Override
    public void messageReceived(final String fromNodeId, final String payload) {
      deliver(fromNodeId, payload);
    }

    @Override
    public void mustLeave(final String reason) {
      onConnectionLost(reason);
    }
  }

  @Override
  public void send(final Serializable msg, @Nullable final INode to) {
    prepareSend(msg, to).run();
  }

  @Override
  public Runnable prepareSend(final Serializable msg, @Nullable final INode to) {
    final String toNodeId = to == null ? null : nodeToNodeId.get(to);
    // Fail silently if the target is unknown, matching the socket messengers' contract.
    if (to != null && toNodeId == null) {
      return () -> {};
    }
    final String payload = serialize(new MessageHeader(to, localNode, msg));
    if (payload == null) {
      return () -> {};
    }
    return signedSession == null
        ? () -> sendToRelay(toNodeId, GameRelayEnvelope.TYPE_GAME, payload)
        : () -> signedSession.send(toNodeId, payload);
  }

  private void sendToRelay(
      @Nullable final String toNodeId, final String type, final String payload) {
    sendToRelay(new GameRelayEnvelope(gameId, toNodeId, localNodeId, type, payload));
  }

  private void sendToRelay(final GameRelayEnvelope envelope) {
    if (shutDown.get()) {
      return;
    }
    try {
      client.sendMessage(envelope);
    } catch (final IllegalStateException e) {
      log.info("Dropping message, the relay connection was closed while sending it", e);
    }
  }

  private @Nullable String serialize(final MessageHeader header) {
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ObjectOutputStream out = objectStreamFactory.create(bytes)) {
      out.writeObject(header);
    } catch (final IOException e) {
      log.error("Failed to serialize outbound message", e);
      return null;
    }
    return Base64.getEncoder().encodeToString(bytes.toByteArray());
  }

  private @Nullable MessageHeader deserialize(final @Nullable String payload) {
    if (payload == null) {
      return null;
    }
    final byte[] bytes = Base64.getDecoder().decode(payload);
    try (ObjectInputStream in = objectStreamFactory.create(new ByteArrayInputStream(bytes))) {
      return (MessageHeader) in.readObject();
    } catch (final IOException | ClassNotFoundException e) {
      log.error("Failed to deserialize inbound message", e);
      return null;
    }
  }

  /** Asks the relay to disconnect a node. The relay ignores this unless we are the host. */
  void sendBoot(final INode target, final boolean ban) {
    final String targetNodeId = nodeToNodeId.get(target);
    if (targetNodeId == null) {
      return;
    }
    if (signedSession != null) {
      signedSession.remove(targetNodeId, ban);
    } else {
      sendToRelay(
          null, GameRelayEnvelope.TYPE_BOOT, GSON.toJson(new BootPayload(targetNodeId, ban)));
    }
  }

  Set<INode> currentNodes() {
    return Set.copyOf(nodeIdToNode.values());
  }

  @Override
  public void addMessageListener(final IMessageListener listener) {
    messageListeners.add(listener);
  }

  @Override
  public void addConnectionChangeListener(final IConnectionChangeListener listener) {
    connectionChangeListeners.add(listener);
  }

  @Override
  public void removeConnectionChangeListener(final IConnectionChangeListener listener) {
    connectionChangeListeners.remove(listener);
  }

  public void addErrorListener(final IMessengerErrorListener listener) {
    errorListeners.add(listener);
  }

  public void removeErrorListener(final IMessengerErrorListener listener) {
    errorListeners.remove(listener);
  }

  private void notifyConnectionChanged(final Consumer<IConnectionChangeListener> notification) {
    try {
      connectionChangeExecutor.execute(
          () -> {
            for (final IConnectionChangeListener listener : connectionChangeListeners) {
              try {
                notification.accept(listener);
              } catch (final RuntimeException e) {
                log.error("Error handling a connection change", e);
              }
            }
          });
    } catch (final RejectedExecutionException e) {
      log.debug("Ignoring connection change during shut down", e);
    }
  }

  @Override
  public INode getLocalNode() {
    return localNode;
  }

  @Override
  public INode getServerNode() {
    return serverNode;
  }

  @Override
  public boolean isConnected() {
    return !shutDown.get() && client.isOpen();
  }

  @Override
  public void shutDown() {
    shutDown.set(true);
    releaseResources();
  }

  private void releaseResources() {
    if (signedSession != null) {
      signedSession.close();
    }
    client.shutdown();
    connectionChangeExecutor.shutdown();
  }
}
