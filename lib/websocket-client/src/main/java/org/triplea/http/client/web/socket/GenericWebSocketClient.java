package org.triplea.http.client.web.socket;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Preconditions;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.net.URI;
import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.annotation.Nonnull;
import lombok.Builder;
import lombok.Synchronized;
import lombok.extern.slf4j.Slf4j;
import org.triplea.http.client.web.socket.messages.MessageType;
import org.triplea.http.client.web.socket.messages.WebSocketMessage;
import org.triplea.http.client.web.socket.messages.envelopes.ServerErrorMessage;

/**
 * A generic client class for creating websocket connections to a server. This client is based
 * around a concept of uniform incoming and outgoing messages (eg: an envelope). This class handles
 * the details of the underlying connection and provides methods to open/close the connection.
 * Furthermore, this class provides a listener API to be notified of incoming message events, a send
 * API, and it automatically converts incoming and outgoing messages to JSON string. In particular
 * this class makes sure that all operations are non-blocking, but keep their initial dispatch
 * order.
 *
 * <p>Note: The error handler passed in is invoked if we get an error connecting to server, or if
 * server sends us an error message.
 */
@Slf4j
public class GenericWebSocketClient implements WebSocket, WebSocketConnectionListener {
  private static final Gson gson = new GsonBuilder().disableHtmlEscaping().create();

  /** These are called whenever connection is closed, whether by us or server. */
  private final Collection<Runnable> connectionClosedListeners = new CopyOnWriteArrayList<>();

  private final Collection<Runnable> connectionResetListeners = new CopyOnWriteArrayList<>();

  private final Collection<Consumer<String>> connectionTerminatedListeners =
      new CopyOnWriteArrayList<>();

  private final Collection<WebSocket.ReconnectionHandler> reconnectionHandlers =
      new CopyOnWriteArrayList<>();

  private final URI websocketUri;
  private final Consumer<String> errorHandler;
  private final Function<URI, WebSocketConnection> webSocketConnectionFactory;

  private WebSocketConnection webSocketConnection;
  private final Set<MessageListener<? extends WebSocketMessage>> listeners = new HashSet<>();

  @Builder
  private static class MessageListener<T extends WebSocketMessage> {
    @Nonnull MessageType<T> messageType;
    @Nonnull Consumer<Object> listener;
    @Nonnull Consumer<T> originalHandler;
  }

  /**
   * @param terminateWhenLost For a server that keeps nothing about a client it lost, so that a new
   *     connection could not go on where the old one ended. A connection that ends without us
   *     asking for it is then reported to the listeners for terminated connections. By default, the
   *     client connects again.
   */
  @Builder
  public GenericWebSocketClient(
      @Nonnull URI websocketUri,
      @Nonnull Consumer<String> errorHandler,
      @Nonnull Map<String, String> headers,
      boolean terminateWhenLost) {
    this(
        new WebSocketProtocolSwapper().apply(websocketUri),
        errorHandler,
        uri -> new WebSocketConnection(uri, headers, terminateWhenLost));
  }

  @VisibleForTesting
  public GenericWebSocketClient(final URI websocketUri, Map<String, String> headers) {
    this(websocketUri, log::warn, headers, false);
  }

  GenericWebSocketClient(
      URI websocketUri,
      Consumer<String> errorHandler,
      Function<URI, WebSocketConnection> webSocketConnectionFactory) {
    Preconditions.checkArgument(
        websocketUri.getScheme().equals("ws") || websocketUri.getScheme().equals("wss"),
        "Websocket URI scheme must be either ws or wss, but was: " + websocketUri);
    this.websocketUri = websocketUri;
    this.errorHandler = errorHandler;
    this.webSocketConnectionFactory = webSocketConnectionFactory;
  }

  @Override
  public boolean isOpen() {
    return webSocketConnection.isOpen();
  }

  @Override
  public void connect() {
    addListener(ServerErrorMessage.TYPE, message -> errorHandler.accept(message.getError()));
    webSocketConnection = webSocketConnectionFactory.apply(websocketUri);
    webSocketConnection.connect(this, errorHandler);
  }

  @Override
  public void addReconnectionListener(final WebSocket.ReconnectionHandler handler) {
    reconnectionHandlers.add(handler);
  }

  @Override
  public void reconnected() {
    connectionResetListeners.forEach(Runnable::run);
    reconnectionHandlers.forEach(WebSocket.ReconnectionHandler::onReconnected);
  }

  @Override
  public void onReconnecting(final int attempt) {
    reconnectionHandlers.forEach(h -> h.onReconnecting(attempt));
  }

  @Override
  public void close() {
    webSocketConnection.close();
  }

  /**
   * Closes the connection AND releases the underlying OkHttp resources (dispatcher thread pool,
   * connection pool, response cache). Use this for a terminal shutdown where this client will not
   * be reused; {@link #close()} only closes the connection and leaves the pools intact for
   * reconnects. Idempotent and safe to call even if {@link #connect()} was never invoked.
   */
  public void shutdown() {
    final WebSocketConnection connection = webSocketConnection;
    if (connection != null) {
      connection.shutdown();
    }
  }

  /**
   * Like {@link #shutdown()}, but without telling the server that we leave. To the server, the
   * connection broke.
   */
  public void abort() {
    final WebSocketConnection connection = webSocketConnection;
    if (connection != null) {
      connection.abort();
    }
  }

  @SuppressWarnings("unchecked")
  @Override
  @Synchronized
  public <T extends WebSocketMessage> void addListener(
      final MessageType<T> messageType, final Consumer<T> messageHandler) {

    final Consumer<Object> messageConsumer = object -> messageHandler.accept((T) object);
    listeners.add(
        MessageListener.<T>builder() //
            .messageType(messageType)
            .listener(messageConsumer)
            .originalHandler(messageHandler)
            .build());
  }

  @Override
  @Synchronized
  public <T extends WebSocketMessage> void removeListener(
      final MessageType<T> messageType, final Consumer<T> messageHandler) {
    listeners.removeIf(
        l -> l.messageType.equals(messageType) && l.originalHandler.equals(messageHandler));
  }

  @Override
  public void sendMessage(final WebSocketMessage message) {
    webSocketConnection.sendMessage(gson.toJson(message.toEnvelope()));
  }

  @Override
  public void addConnectionClosedListener(final Runnable connectionClosedListener) {
    connectionClosedListeners.add(connectionClosedListener);
  }

  @Override
  public void addConnectionTerminatedListener(final Consumer<String> connectionTerminatedListener) {
    connectionTerminatedListeners.add(connectionTerminatedListener);
  }

  @Override
  public void addConnectionResetListener(Runnable listener) {
    connectionResetListeners.add(listener);
  }

  @Override
  @Synchronized
  public void messageReceived(final String message) {
    final MessageEnvelope converted = gson.fromJson(message, MessageEnvelope.class);
    for (var listener : listeners) {
      if (converted.messageTypeIs(listener.messageType)) {
        listener.listener.accept(converted.getPayload(listener.messageType.getPayloadType()));
      }
    }
  }

  /** Invoked when the client disconnects */
  @Override
  public void connectionClosed() {
    connectionClosedListeners.forEach(Runnable::run);
  }

  @Override
  public void connectionTerminated(final String reason) {
    connectionTerminatedListeners.forEach(
        terminationListener -> terminationListener.accept(reason));
  }

  @Override
  public void handleError(final Throwable exception) {
    log.error("Web Socket error", exception);
    errorHandler.accept(exception.getMessage());
  }
}
