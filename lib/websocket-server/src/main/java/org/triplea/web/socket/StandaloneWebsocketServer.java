package org.triplea.web.socket;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Throwables;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.websocket.CloseReason;
import lombok.extern.slf4j.Slf4j;
import org.java_websocket.WebSocket;
import org.java_websocket.exceptions.InvalidDataException;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.WebSocketServer;

@Slf4j
public class StandaloneWebsocketServer extends WebSocketServer {
  private static final int BIND_TIMEOUT_SECONDS = 10;

  /** The largest message that our client can send: OkHttp's limit on its send queue. */
  @VisibleForTesting static final int MAX_MESSAGE_BYTES = 16 * 1024 * 1024;

  private final LimitedLog clientLog = new LimitedLog(StandaloneWebsocketServer.class);
  private final GenericWebSocket genericWebSocket;
  private final CompletableFuture<Void> bound = new CompletableFuture<>();

  public StandaloneWebsocketServer(
      final WebSocketMessagingBus webSocketMessagingBus, final int portToOpen) {
    this(new GenericWebSocket(webSocketMessagingBus), portToOpen);
  }

  public StandaloneWebsocketServer(final GenericWebSocket genericWebSocket, final int portToOpen) {
    this(genericWebSocket, new InetSocketAddress(portToOpen));
  }

  public StandaloneWebsocketServer(
      final GenericWebSocket genericWebSocket, final InetSocketAddress bindAddress) {
    super(bindAddress, List.of(new LimitedDraft()));
    this.genericWebSocket = genericWebSocket;
    // Otherwise a small message waits until the client has confirmed the one before it.
    setTcpNoDelay(true);
    // Lets a server restart on the port of one that has just stopped.
    setReuseAddr(true);
    setWebSocketFactory(new ConnectionAcceptor());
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
  public void onOpen(final WebSocket webSocket, final ClientHandshake handshake) {
    genericWebSocket.onOpen(webSocket);
  }

  @Override
  public void onClose(
      final WebSocket webSocket, final int code, final String reason, final boolean remote) {
    genericWebSocket.onClose(webSocket, new CloseReason(() -> code, reason));
  }

  @Override
  public void onMessage(final WebSocket webSocket, final String message) {
    genericWebSocket.onMessage(webSocket, message);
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
      super.stop();
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      log.warn(
          "Shutdown terminated early, game server may not be fully stopped. "
              + "Terminate any remaining java processes to ensure it is stopped.",
          e);
    }
  }
}
