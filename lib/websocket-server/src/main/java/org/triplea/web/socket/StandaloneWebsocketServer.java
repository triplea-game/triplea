package org.triplea.web.socket;

import com.google.common.base.Throwables;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.websocket.CloseReason;
import lombok.extern.slf4j.Slf4j;
import org.java_websocket.WebSocket;
import org.java_websocket.WebSocketAdapter;
import org.java_websocket.WebSocketImpl;
import org.java_websocket.drafts.Draft;
import org.java_websocket.enums.ReadyState;
import org.java_websocket.framing.CloseFrame;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.DefaultWebSocketServerFactory;
import org.java_websocket.server.WebSocketServer;
import org.triplea.java.Interruptibles;

@Slf4j
public class StandaloneWebsocketServer extends WebSocketServer {
  private static final int BIND_TIMEOUT_SECONDS = 10;
  private static final Duration HANDSHAKE_TIMEOUT = Duration.ofSeconds(5);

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
    super(bindAddress);
    this.genericWebSocket = genericWebSocket;
    // Lets a server restart on the port of one that has just stopped.
    setReuseAddr(true);
    setWebSocketFactory(new HandshakeTimeoutFactory());
  }

  /**
   * Closes connections that do not become websockets soon after they open. The library lets them
   * wait forever, which a client that speaks another protocol does too.
   */
  private static class HandshakeTimeoutFactory extends DefaultWebSocketServerFactory {
    @Override
    public WebSocketImpl createWebSocket(final WebSocketAdapter adapter, final List<Draft> drafts) {
      final WebSocketImpl webSocket = super.createWebSocket(adapter, drafts);
      Thread.startVirtualThread(
          () -> {
            Interruptibles.sleep(HANDSHAKE_TIMEOUT.toMillis());
            if (webSocket.getReadyState() == ReadyState.NOT_YET_CONNECTED) {
              webSocket.closeConnection(CloseFrame.PROTOCOL_ERROR, "No websocket handshake");
            }
          });
      return webSocket;
    }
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
