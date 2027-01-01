package org.triplea.web.socket;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Throwables;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.extern.slf4j.Slf4j;
import org.java_websocket.WebSocket;
import org.java_websocket.drafts.Draft;
import org.java_websocket.exceptions.InvalidDataException;
import org.java_websocket.exceptions.WebsocketNotConnectedException;
import org.java_websocket.framing.Framedata;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.handshake.ServerHandshakeBuilder;
import org.java_websocket.server.WebSocketServer;
import org.triplea.java.Interruptibles;

@Slf4j
public class StandaloneWebsocketServer extends WebSocketServer {
  private static final int BIND_TIMEOUT_SECONDS = 10;

  /** The largest message that our client can send: OkHttp's limit on its send queue. */
  @VisibleForTesting static final int MAX_MESSAGE_BYTES = 16 * 1024 * 1024;

  /** More than are ever queued for a client that reads. */
  private static final int MAX_WAITING_PONGS = 16;

  private static final Duration CHECK_INTERVAL = Duration.ofMillis(50);

  private final LimitedLog clientLog = new LimitedLog(StandaloneWebsocketServer.class);
  private final GenericWebSocket genericWebSocket;
  private final ConnectionAcceptor connectionAcceptor;
  private final CompletableFuture<Void> bound = new CompletableFuture<>();
  private final CountDownLatch ended = new CountDownLatch(1);

  /**
   * @param trustedProxies Reverse proxies in front of this server, if any. For connections from
   *     these, the client's address is the last one in the {@code X-Forwarded-For} header, which is
   *     the one that the proxy itself has put there. From anyone else, that header is ignored.
   */
  public StandaloneWebsocketServer(
      final GenericWebSocket genericWebSocket,
      final InetSocketAddress bindAddress,
      final ConnectionLimits limits,
      final Set<InetAddress> trustedProxies) {
    this(
        genericWebSocket,
        bindAddress,
        limits,
        trustedProxies,
        // Handling one message of the largest size can take another third of what Java may use.
        new MemoryBudget(Runtime.getRuntime().maxMemory() / 3));
  }

  @VisibleForTesting
  StandaloneWebsocketServer(
      final GenericWebSocket genericWebSocket,
      final InetSocketAddress bindAddress,
      final ConnectionLimits limits,
      final Set<InetAddress> trustedProxies,
      final MemoryBudget memoryBudget) {
    super(bindAddress, List.of(new LimitedDraft(new Object())));
    this.genericWebSocket = genericWebSocket;
    // Otherwise a small message waits until the client has confirmed the one before it.
    setTcpNoDelay(true);
    // Lets a server restart on the port of one that has just stopped.
    setReuseAddr(true);
    connectionAcceptor = new ConnectionAcceptor(limits, Set.copyOf(trustedProxies), memoryBudget);
    setWebSocketFactory(connectionAcceptor);
  }

  /**
   * Starts the server and waits until it is listening. {@link #start()} alone reports a failure to
   * bind only to {@link #onError}.
   *
   * @throws IOException If the server cannot listen on its port, eg: a {@link
   *     java.net.BindException} because the port is in use.
   */
  public void startAndAwaitBind() throws IOException {
    start();
    try {
      bound.get(BIND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    } catch (final ExecutionException e) {
      Throwables.throwIfInstanceOf(e.getCause(), IOException.class);
      throw new IOException(e.getCause());
    } catch (final TimeoutException e) {
      throw new IOException("Timed out starting websocket server", e);
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("Interrupted while starting websocket server", e);
    }
  }

  @Override
  public void run() {
    final Thread connectionCheck = Thread.startVirtualThread(this::checkConnections);
    try {
      super.run();
    } finally {
      connectionCheck.interrupt();
      ended.countDown();
    }
  }

  /**
   * Waits until the server has ended, by {@link #shutdown()} or by itself: the library stops it
   * after an error that it cannot go on from, but the process stays.
   */
  public void awaitEnd() throws InterruptedException {
    ended.await();
  }

  private void checkConnections() {
    while (Interruptibles.sleep(CHECK_INTERVAL.toMillis())) {
      try {
        for (final ServerConnection connection : connectionAcceptor.getConnections()) {
          connection.closeIfOverdue();
          resumeWriting(connection);
        }
      } catch (final RuntimeException e) {
        // This thread is the only one to check.
        log.error("Failed to check the connections", e);
      }
    }
  }

  /**
   * The library can miss that there is something to send: once a connection has sent everything, it
   * stops watching it, even if more was queued at that very moment. That would then wait until
   * something else is sent, which can take until the client's next ping.
   */
  private void resumeWriting(final ServerConnection connection) {
    if (connection.hasBufferedData()) {
      onWriteDemand(connection);
    }
  }

  @Override
  public ServerHandshakeBuilder onWebsocketHandshakeReceivedAsServer(
      final WebSocket webSocket, final Draft draft, final ClientHandshake request)
      throws InvalidDataException {
    final ServerConnection connection = (ServerConnection) webSocket;
    connectionAcceptor.identifyClient(connection, request.getFieldValue("X-Forwarded-For"));
    ((LimitedDraft) draft).setConnection(connection);
    return super.onWebsocketHandshakeReceivedAsServer(webSocket, draft, request);
  }

  @Override
  public void onOpen(final WebSocket webSocket, final ClientHandshake handshake) {
    genericWebSocket.onOpen(webSocket);
  }

  @Override
  public void onClose(
      final WebSocket webSocket, final int code, final String reason, final boolean remote) {
    genericWebSocket.onClose(webSocket);
  }

  @Override
  public void onMessage(final WebSocket webSocket, final String message) {
    genericWebSocket.onMessage(webSocket, message);
  }

  /** Leaves out the reply if too many wait already, because the client does not read them. */
  @Override
  public void onWebsocketPing(final WebSocket webSocket, final Framedata ping) {
    if (((ServerConnection) webSocket).outQueue.size() < MAX_WAITING_PONGS) {
      try {
        super.onWebsocketPing(webSocket, ping);
      } catch (final WebsocketNotConnectedException e) {
        // The library would log this as an error.
        log.debug("Connection closed before the reply to a ping", e);
      }
    }
  }

  @Override
  public void onError(final WebSocket webSocket, final Exception exception) {
    // The other end sent bad data, and the library closes its connection. Stays below 'warn', which
    // a player who hosts would see as an error dialog.
    if (exception instanceof InvalidDataException) {
      clientLog.info(
          "Bad data from {}: {}", webSocket.getRemoteSocketAddress(), exception.toString());
      return;
    }
    // Errors of the server itself, eg: a failed bind, come without a connection.
    if (webSocket != null) {
      genericWebSocket.onError(webSocket, exception);
    } else if (!bound.completeExceptionally(exception)) {
      log.error("Websocket server error", exception);
    }
  }

  @Override
  public void onStart() {
    bound.complete(null);
  }

  public void shutdown() {
    try {
      // With a reason, so that clients can tell this from a broken connection
      super.stop(0, "The game server has stopped");
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      log.warn(
          "Shutdown terminated early, game server may not be fully stopped. "
              + "Terminate any remaining java processes to ensure it is stopped.",
          e);
    }
  }
}
