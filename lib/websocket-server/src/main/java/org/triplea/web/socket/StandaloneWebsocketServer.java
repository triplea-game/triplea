package org.triplea.web.socket;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Throwables;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.StandardSocketOptions;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.SocketChannel;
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
import org.java_websocket.drafts.Draft_6455;
import org.java_websocket.enums.ReadyState;
import org.java_websocket.exceptions.InvalidDataException;
import org.java_websocket.exceptions.LimitExceededException;
import org.java_websocket.framing.CloseFrame;
import org.java_websocket.framing.DataFrame;
import org.java_websocket.framing.Framedata;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.DefaultWebSocketServerFactory;
import org.java_websocket.server.WebSocketServer;
import org.triplea.java.Interruptibles;

@Slf4j
public class StandaloneWebsocketServer extends WebSocketServer {
  private static final int BIND_TIMEOUT_SECONDS = 10;
  private static final Duration HANDSHAKE_TIMEOUT = Duration.ofSeconds(5);
  private static final int SEND_BUFFER_BYTES = 256 * 1024;

  /** The largest message that our client can send: OkHttp's limit on its send queue. */
  @VisibleForTesting static final int MAX_MESSAGE_BYTES = 16 * 1024 * 1024;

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
    super(bindAddress, List.of(new SizeLimitedDraft()));
    this.genericWebSocket = genericWebSocket;
    // Otherwise a small message waits until the client has confirmed the one before it.
    setTcpNoDelay(true);
    // Lets a server restart on the port of one that has just stopped.
    setReuseAddr(true);
    setWebSocketFactory(new ConnectionFactory());
  }

  /**
   * Closes a connection that sends a message over {@link #MAX_MESSAGE_BYTES}. The library's own
   * limit rejects a large frame before allocating memory for it, but does not count the middle
   * fragments of a message until its last one arrives, which may be never.
   */
  private static class SizeLimitedDraft extends Draft_6455 {
    /** Small fragments cost more memory than their payload, and an empty one is not free. */
    private static final int MIN_FRAGMENT_COST = 128;

    private long messageBytes;

    SizeLimitedDraft() {
      super(List.of(), MAX_MESSAGE_BYTES);
    }

    @Override
    public Draft copyInstance() {
      return new SizeLimitedDraft();
    }

    @Override
    public void processFrame(final WebSocketImpl webSocket, final Framedata frame)
        throws InvalidDataException {
      if (frame instanceof DataFrame) {
        messageBytes += Math.max(MIN_FRAGMENT_COST, frame.getPayloadData().remaining());
        if (messageBytes > MAX_MESSAGE_BYTES) {
          throw new LimitExceededException("Message is too large", MAX_MESSAGE_BYTES);
        }
        if (frame.isFin()) {
          messageBytes = 0;
        }
      }
      super.processFrame(webSocket, frame);
    }
  }

  /**
   * Closes connections that do not become websockets soon after they open. The library lets them
   * wait forever, which a client that speaks another protocol does too.
   *
   * <p>Takes any received data as proof that a connection is alive. The library accepts only a
   * pong, which a client that is sending a large message cannot send until it is done.
   */
  private static class ConnectionFactory extends DefaultWebSocketServerFactory {
    @Override
    public WebSocketImpl createWebSocket(final WebSocketAdapter adapter, final List<Draft> drafts) {
      final WebSocketImpl webSocket =
          new WebSocketImpl(adapter, drafts) {
            @Override
            public void decode(final ByteBuffer received) {
              updateLastPong();
              super.decode(received);
            }
          };
      Thread.startVirtualThread(
          () -> {
            Interruptibles.sleep(HANDSHAKE_TIMEOUT.toMillis());
            if (webSocket.getReadyState() == ReadyState.NOT_YET_CONNECTED) {
              webSocket.closeConnection(CloseFrame.PROTOCOL_ERROR, "No websocket handshake");
            }
          });
      return webSocket;
    }

    /** Left alone, the system may grow the buffer until a pong waits a minute behind its data. */
    @Override
    public SocketChannel wrapChannel(final SocketChannel channel, final SelectionKey key) {
      try {
        channel.setOption(StandardSocketOptions.SO_SNDBUF, SEND_BUFFER_BYTES);
      } catch (final IOException e) {
        log.debug("Connection closed as soon as it opened", e);
      }
      return channel;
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
