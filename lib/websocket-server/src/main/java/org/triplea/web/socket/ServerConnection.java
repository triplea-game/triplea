package org.triplea.web.socket;

import com.google.common.base.Preconditions;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import lombok.Getter;
import org.java_websocket.WebSocketAdapter;
import org.java_websocket.WebSocketImpl;
import org.java_websocket.drafts.Draft;
import org.java_websocket.enums.ReadyState;
import org.java_websocket.framing.CloseFrame;

/**
 * One client's connection.
 *
 * <p>Takes any received data as proof that a connection is alive. The library accepts only a pong,
 * which a client that is sending a large message cannot send until it is done.
 */
class ServerConnection extends WebSocketImpl {
  private static final Duration HANDSHAKE_TIMEOUT = Duration.ofSeconds(5);

  /** How long the other end has to take the reason for a close. */
  private static final Duration CLOSE_TIMEOUT = Duration.ofSeconds(3);

  /** Far more than the headers that a client or a proxy sends. */
  private static final int MAX_HANDSHAKE_BYTES = 64 * 1024;

  private final ConnectionLimits limits;
  @Getter private final MemoryBudget.Share memory;
  @Getter private final PacedSender sender;
  private final Consumer<ServerConnection> onClosed;

  private final long openedNanos = System.nanoTime();
  private int handshakeBytes;

  /** Whether the application has not admitted the client yet. */
  @Getter private volatile boolean stranger = true;

  /** The client's address, as far as known: a proxy says only with the handshake whom it is for. */
  @Nullable private volatile InetSocketAddress client;

  private volatile boolean closedByClient = false;

  /** See {@link WebSocketSession#isBroken}. */
  @Getter private volatile boolean broken = false;

  /** Null until the connection is being closed. */
  @Nullable private volatile Long closingSinceNanos;

  /**
   * @param onClosed Called when the connection is gone.
   */
  ServerConnection(
      final WebSocketAdapter adapter,
      final List<Draft> drafts,
      final ConnectionLimits limits,
      final MemoryBudget memoryBudget,
      final Consumer<ServerConnection> onClosed) {
    super(adapter, drafts);
    this.limits = limits;
    this.onClosed = onClosed;
    memory =
        memoryBudget.newShare(
            this::getClientAddress,
            () ->
                getSender()
                    .abort("The server is overloaded, and your connection used the most memory"));
    sender = new PacedSender(this, memory);
  }

  void admit() {
    stranger = false;
  }

  int maxMessageBytes() {
    return stranger
        ? limits.maxStrangerMessageBytes()
        : StandaloneWebsocketServer.MAX_MESSAGE_BYTES;
  }

  void setPeer(final Socket peer) {
    client = new InetSocketAddress(peer.getInetAddress(), peer.getPort());
  }

  /** Names the client that a trusted proxy opened this connection for. */
  void setProxiedClient(final InetAddress address) {
    client = new InetSocketAddress(address, 0);
  }

  InetAddress getClientAddress() {
    return getRemoteSocketAddress().getAddress();
  }

  /**
   * Returns the client's address, without its port if the client is behind a trusted proxy. Unlike
   * the library's own, it is still known after the connection has closed.
   */
  @Override
  public InetSocketAddress getRemoteSocketAddress() {
    return Preconditions.checkNotNull(client, "Not connected yet");
  }

  @Override
  public void decode(final ByteBuffer received) {
    updateLastPong();
    if (getReadyState() == ReadyState.NOT_YET_CONNECTED) {
      // The library keeps an unfinished handshake in memory, however long it gets.
      handshakeBytes += received.remaining();
      if (handshakeBytes > MAX_HANDSHAKE_BYTES) {
        closeConnection(CloseFrame.TOOBIG, "Handshake is too large");
        return;
      }
    }
    super.decode(received);
  }

  @Override
  public void close(final int code, final String message, final boolean remote) {
    if (remote) {
      // Before the reply: the client can be gone before the library has noted that this is no error
      closedByClient = true;
    }
    super.close(code, message, remote);
  }

  /** Every close goes through here, unless it ends the connection at once. */
  @Override
  public synchronized void flushAndClose(
      final int code, final String message, final boolean remote) {
    if (closingSinceNanos == null) {
      closingSinceNanos = System.nanoTime();
    }
    super.flushAndClose(code, message, remote);
  }

  @Override
  public void closeConnection(final int code, final String message, final boolean remote) {
    if (code == CloseFrame.ABNORMAL_CLOSE
        && getReadyState() != ReadyState.CLOSED
        && !closedByClient) {
      broken = true;
    }
    super.closeConnection(code, message, remote);
    memory.close();
    onClosed.accept(this);
  }

  /**
   * Closes the connection if it did not become a websocket, was not admitted, or did not finish
   * closing in time. The library waits forever for each of these. A client that speaks another
   * protocol does so too, and one that does not read keeps a connection from closing.
   */
  void closeIfOverdue() {
    final Long closingSince = closingSinceNanos;
    if (closingSince != null) {
      if (isOlderThan(CLOSE_TIMEOUT, closingSince)) {
        closeConnection(CloseFrame.ABNORMAL_CLOSE, "Did not close in time");
      }
    } else if (getReadyState() == ReadyState.NOT_YET_CONNECTED) {
      if (isOlderThan(HANDSHAKE_TIMEOUT, openedNanos)) {
        closeConnection(CloseFrame.PROTOCOL_ERROR, "No websocket handshake");
      }
    } else if (stranger && isOlderThan(limits.admissionTimeout(), openedNanos)) {
      close(CloseFrame.POLICY_VALIDATION, "Took too long to join");
    }
  }

  private static boolean isOlderThan(final Duration age, final long sinceNanos) {
    return System.nanoTime() - sinceNanos > age.toNanos();
  }
}
