package org.triplea.http.client.web.socket;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Preconditions;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import okhttp3.Cache;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.Utf8;
import org.triplea.java.Interruptibles;

/**
 * Component to manage a websocket connection. Responsible for:
 *
 * <ul>
 *   <li>initiating the connection (blocking)
 *   <li>sending message requests after the connection to server has been established (async)
 *   <li>triggering listener callbacks when messages are received from server
 *   <li>closing the websocket connection (async)
 *   <li>Issuing periodic keep-alive messages (ping) to keep the websocket connection open
 * </ul>
 */
@Slf4j
class WebSocketConnection {
  @VisibleForTesting static final int DEFAULT_CONNECT_TIMEOUT_MILLIS = 5000;

  @VisibleForTesting static final String CLIENT_DISCONNECT_MESSAGE = "Client disconnect.";

  /**
   * Start of the close reason sent by the lobby server when a player has been banned; the server
   * may append the ban duration.
   */
  private static final String SERVER_BAN_DISCONNECT_PREFIX = "You have been banned";

  /** Close reason sent by the lobby server when a moderator disconnects a player. */
  private static final String SERVER_MODERATOR_DISCONNECT_MESSAGE = "Disconnected by moderator";

  /** Normal closure status code per RFC 6455. */
  @VisibleForTesting static final int NORMAL_CLOSURE = 1000;

  /** How often OkHttp sends keep-alive pings; the connection fails if no pong is received. */
  private static final Duration PING_INTERVAL = Duration.ofSeconds(30);

  private static final long RECONNECT_BACKOFF_MILLIS = 5000;

  /** OkHttp closes the connection if it would have to queue more. */
  @VisibleForTesting static final long MAX_OKHTTP_QUEUE_BYTES = 16 * 1024 * 1024;

  private static final long ROOM_CHECK_INTERVAL_MILLIS = 50;

  private WebSocketConnectionListener listener;

  /** Invoked if the initial connection (including the single retry) fails. */
  private Consumer<String> errorHandler;

  /**
   * Messages that wait for the connection to open, or for room in the queue of OkHttp. They are
   * sent in order.
   */
  private final Queue<String> queuedMessages = new ArrayDeque<>();

  /** Whether a thread sends the queued messages as soon as there is room. Guarded by the queue. */
  private boolean waitingForRoom = false;

  private final Map<String, String> headers;

  /**
   * State variable to track open connection, this value is set and checked under the same
   * synchronization lock.
   */
  @Setter(
      value = AccessLevel.PACKAGE,
      onMethod_ = {@VisibleForTesting})
  private volatile boolean connectionIsOpen = false;

  @Setter(
      value = AccessLevel.PACKAGE,
      onMethod_ = {@VisibleForTesting})
  private OkHttpClient httpClient = defaultHttpClient();

  private final URI serverUri;

  /**
   * Whether to report a lost connection with {@link
   * WebSocketConnectionListener#connectionTerminated} rather than to connect again.
   */
  private final boolean terminateWhenLost;

  private volatile boolean closed = false;

  /** Whether it was closed by {@link #abort}. */
  private volatile boolean aborted = false;

  /** Why the server is closing the connection; empty if it is not, or gave no reason. */
  private volatile String serverCloseReason = "";

  @Nullable private Thread reconnectThread;

  private volatile WebSocket client;

  /**
   * Completed when the in-progress connect attempt opens, or completed exceptionally when it fails.
   * Bridges OkHttp's async callbacks to the imperative connect/reconnect flow.
   */
  private volatile CompletableFuture<WebSocket> connectFuture;

  @Getter(
      value = AccessLevel.PACKAGE,
      onMethod_ = {@VisibleForTesting})
  private final WebSocketListener internalListener = new InternalWebSocketListener();

  WebSocketConnection(
      final URI serverUri, final Map<String, String> headers, final boolean terminateWhenLost) {
    this.serverUri = serverUri;
    this.headers = headers;
    this.terminateWhenLost = terminateWhenLost;
  }

  @VisibleForTesting
  static OkHttpClient defaultHttpClient() {
    return new OkHttpClient.Builder()
        .socketFactory(new NoDelaySocketFactory())
        .connectTimeout(Duration.ofMillis(DEFAULT_CONNECT_TIMEOUT_MILLIS))
        .pingInterval(PING_INTERVAL)
        .build();
  }

  public boolean isOpen() {
    return client != null && connectionIsOpen;
  }

  /** Does an async close of the current websocket connection. */
  void close() {
    closed = true;
    if (reconnectThread != null) {
      reconnectThread.interrupt();
    }
    // Client can be null if the connection hasn't completely opened yet.
    // This null check prevents a potential NPE, which should rarely ever occur.
    final WebSocket currentClient = client;
    if (currentClient != null) {
      currentClient.close(NORMAL_CLOSURE, CLIENT_DISCONNECT_MESSAGE);
    }
  }

  /**
   * Closes the connection (like {@link #close()}) and additionally releases the underlying OkHttp
   * resources: the dispatcher thread pool, the connection pool, and the response cache if present.
   * Use this for a terminal shutdown where this connection will not be reused; {@link #close()}
   * leaves the pools intact (e.g. for reconnects). Idempotent and safe to call more than once.
   */
  void shutdown() {
    close();
    if (!connectionIsOpen) {
      // Ends an attempt to connect. An open connection would break off before the server has
      // learned that we close it.
      httpClient.dispatcher().cancelAll();
    }
    releaseResources();
  }

  /**
   * Like {@link #shutdown()}, but breaks the connection off, so that the server doesn't take it for
   * a goodbye.
   */
  void abort() {
    aborted = true;
    closed = true;
    final WebSocket currentClient = client;
    if (currentClient != null) {
      currentClient.cancel();
    }
    httpClient.dispatcher().cancelAll();
    releaseResources();
  }

  private void releaseResources() {
    httpClient.dispatcher().executorService().shutdown();
    httpClient.connectionPool().evictAll();
    final Cache cache = httpClient.cache();
    if (cache != null) {
      try {
        cache.close();
      } catch (final IOException e) {
        log.info("Ignoring error while closing OkHttp cache during shutdown", e);
      }
    }
  }

  /**
   * Initiates a non-blocking websocket connection.
   *
   * @param errorHandler Invoked if there is a failure to connect.
   * @throws IllegalStateException Thrown if connection is already open (eg: connect called twice).
   * @throws IllegalStateException Thrown if connection has been closed (ie: 'close()' was called)
   */
  void connect(final WebSocketConnectionListener listener, final Consumer<String> errorHandler) {
    this.listener = Preconditions.checkNotNull(listener);
    this.errorHandler = errorHandler;
    Preconditions.checkState(client == null);
    Preconditions.checkState(!closed);

    attemptConnect()
        .exceptionally(
            throwable -> {
              // Do a single retry with fixed back-off
              log.info("Failed to connect, will retry", throwable);
              Interruptibles.sleep(1000);
              retryConnection();
              return null;
            });
  }

  private void retryConnection() {
    if (closed) {
      return;
    }
    connectionIsOpen = false;
    attemptConnect()
        .exceptionally(
            throwable -> {
              log.info("Failed to connect", throwable);
              if (!closed) {
                errorHandler.accept("Failed to connect: " + throwable.getMessage());
              }
              return null;
            });
  }

  /**
   * Opens a new websocket. OkHttp's {@code newWebSocket} returns immediately; success or failure is
   * delivered via {@link InternalWebSocketListener}, which completes the returned future.
   */
  private CompletableFuture<WebSocket> attemptConnect() {
    final CompletableFuture<WebSocket> future = new CompletableFuture<>();
    connectFuture = future;
    httpClient.newWebSocket(buildConnectRequest(), internalListener);
    return future;
  }

  private Request buildConnectRequest() {
    // OkHttp connects over an http/https URL; serverUri uses ws/wss (set by
    // WebSocketProtocolSwapper), so swap the scheme back: ws -> http, wss -> https.
    final String httpUrl = serverUri.toString().replaceFirst("^ws", "http");
    final Request.Builder requestBuilder = new Request.Builder().url(httpUrl);
    headers.forEach(requestBuilder::addHeader);
    return requestBuilder.build();
  }

  /**
   * Spawns a virtual thread that retries the connection indefinitely with a fixed back-off between
   * attempts, notifying the listener on each attempt. The loop exits only when the thread is
   * interrupted (i.e. {@link #close()} is called, which happens when the lobby frame is closed or
   * the user clicks "Disconnect & Exit" in the reconnect overlay). On success calls {@link
   * WebSocketConnectionListener#reconnected()}.
   *
   * <p>If a reconnect is already in process, then no-ops.
   */
  private void reconnectAsync() {
    if (reconnectThread != null && reconnectThread.isAlive()) {
      return;
    }
    reconnectThread =
        Thread.ofVirtual()
            .name("websocket-reconnect-thread")
            .start(
                () -> {
                  int attempt = 1;
                  while (!Thread.currentThread().isInterrupted()) {
                    listener.onReconnecting(attempt++);
                    connectionIsOpen = false;
                    try {
                      attemptConnect()
                          .get(DEFAULT_CONNECT_TIMEOUT_MILLIS * 2L, TimeUnit.MILLISECONDS);
                      log.info("Successfully reconnected on attempt {}", attempt - 1);
                      listener.reconnected();
                      return;
                    } catch (final InterruptedException e) {
                      Thread.currentThread().interrupt();
                      log.info("Reconnect thread interrupted, stopping retries");
                      return;
                    } catch (final Exception e) {
                      log.info("Reconnect attempt {} failed: {}", attempt - 1, e.getMessage());
                      try {
                        Thread.sleep(RECONNECT_BACKOFF_MILLIS);
                      } catch (final InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        log.info("Reconnect thread interrupted during back-off, stopping retries");
                        return;
                      }
                    }
                  }
                });
  }

  /**
   * Sends a message asynchronously. Messages are queued until a connection has been established and
   * the messages before them are on their way.
   *
   * @throws IllegalStateException If the connection has been closed.
   */
  void sendMessage(final String message) {
    Preconditions.checkState(!closed);

    // Synchronized to make sure that the connection does not open right after we check it.
    // If the connection is not yet open, the synchronized block should guarantee that we add
    // to the queued message queue before we start flushing it.
    synchronized (queuedMessages) {
      queuedMessages.add(message);
      sendQueuedMessages();
    }
  }

  /** Must be called while synchronized on the queue. */
  private void sendQueuedMessages() {
    while (connectionIsOpen && !queuedMessages.isEmpty() && hasRoomFor(queuedMessages.peek())) {
      if (!client.send(queuedMessages.remove())) {
        log.error("Failed to send text, message dropped (connection closing or message too large)");
      }
    }
    if (connectionIsOpen && !queuedMessages.isEmpty() && !waitingForRoom) {
      waitingForRoom = true;
      Thread.ofVirtual().name("websocket-queue").start(this::sendWhenThereIsRoom);
    }
  }

  private boolean hasRoomFor(final String message) {
    final long queuedBytes = client.queueSize();
    // What is too large for an empty queue would wait forever
    return queuedBytes == 0 || queuedBytes + Utf8.size(message) <= MAX_OKHTTP_QUEUE_BYTES;
  }

  /** OkHttp doesn't tell when it has room again. */
  private void sendWhenThereIsRoom() {
    while (true) {
      Interruptibles.sleep(ROOM_CHECK_INTERVAL_MILLIS);
      synchronized (queuedMessages) {
        sendQueuedMessages();
        if (closed || !connectionIsOpen || queuedMessages.isEmpty()) {
          waitingForRoom = false;
          return;
        }
      }
    }
  }

  @VisibleForTesting
  class InternalWebSocketListener extends WebSocketListener {

    @Override
    public void onOpen(final WebSocket webSocket, final Response response) {
      if (aborted) {
        webSocket.cancel();
        return;
      }
      synchronized (queuedMessages) {
        client = webSocket;
        connectionIsOpen = true;
        sendQueuedMessages();
      }
      if (closed) {
        webSocket.close(NORMAL_CLOSURE, CLIENT_DISCONNECT_MESSAGE);
      }
      final CompletableFuture<WebSocket> future = connectFuture;
      if (future != null) {
        future.complete(webSocket);
      }
    }

    @Override
    public void onMessage(final WebSocket webSocket, final String text) {
      // OkHttp reassembles fragments and delivers each complete message once, in order, on a
      // single reader thread, so no accumulation or synchronization is needed here.
      listener.messageReceived(text);
    }

    @Override
    public void onClosing(final WebSocket webSocket, final int code, final String reason) {
      // The server initiated the close handshake; complete it so the socket shuts down cleanly.
      // The reason-based handling happens in onClosed, or in onFailure: a server that does not wait
      // for our answer can be gone before it is sent.
      serverCloseReason = reason;
      webSocket.close(NORMAL_CLOSURE, null);
    }

    @Override
    public void onClosed(final WebSocket webSocket, final int code, final String reason) {
      connectionIsOpen = false;
      log.info("Connection closed, reason: '{}'", reason);

      if (closed || reason.equals(CLIENT_DISCONNECT_MESSAGE)) {
        listener.connectionClosed();
        return;
      }

      if (terminateWhenLost || isRemovedByModerator(reason)) {
        log.info("Connection terminated by server: {}", reason);
        listener.connectionTerminated(reason);
        return;
      }

      log.info("Unexpected disconnect, attempting to reconnect...");
      reconnectAsync();
    }

    private static boolean isRemovedByModerator(final String closeReason) {
      return closeReason.startsWith(SERVER_BAN_DISCONNECT_PREFIX)
          || closeReason.equals(SERVER_MODERATOR_DISCONNECT_MESSAGE);
    }

    @Override
    public void onFailure(
        final WebSocket webSocket, final Throwable t, @Nullable final Response response) {
      connectionIsOpen = false;
      final CompletableFuture<WebSocket> future = connectFuture;
      if (future != null && !future.isDone()) {
        // A connect/reconnect attempt failed; whoever awaits this future decides whether to retry.
        future.completeExceptionally(t);
      } else if (!closed && terminateWhenLost) {
        log.info("Websocket connection failed", t);
        listener.connectionTerminated(serverCloseReason);
      } else if (!closed) {
        // An established connection dropped unexpectedly.
        log.info("Websocket connection failed, attempting to reconnect...", t);
        reconnectAsync();
      }
    }
  }
}
