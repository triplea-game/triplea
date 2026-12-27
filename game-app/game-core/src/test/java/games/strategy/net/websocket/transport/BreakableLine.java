package games.strategy.net.websocket.transport;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.triplea.game.server.GameRelayServer;

/** A network between a player and a relay, which a test can break and repair. */
final class BreakableLine implements AutoCloseable {
  private final int relayPort;
  private final ServerSocket serverSocket =
      new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
  private final Queue<Socket> sockets = new ConcurrentLinkedQueue<>();
  private volatile boolean broken = false;

  BreakableLine(final URI relayUri) throws IOException {
    relayPort = relayUri.getPort();
    Thread.startVirtualThread(this::acceptConnections);
  }

  URI getUri() {
    return GameRelayServer.createLocalhostConnectionUri(serverSocket.getLocalPort());
  }

  /** Ends all connections without a goodbye, and lets no new ones through. */
  void breakDown() {
    broken = true;
    sockets.forEach(BreakableLine::closeQuietly);
    sockets.clear();
  }

  void repair() {
    broken = false;
  }

  private void acceptConnections() {
    while (!serverSocket.isClosed()) {
      try {
        final Socket player = serverSocket.accept();
        if (broken) {
          player.close();
          continue;
        }
        final Socket relay = new Socket(InetAddress.getLoopbackAddress(), relayPort);
        sockets.add(player);
        sockets.add(relay);
        Thread.startVirtualThread(() -> pass(player, relay));
        Thread.startVirtualThread(() -> pass(relay, player));
      } catch (final IOException e) {
        // The test is over, or the relay is gone
      }
    }
  }

  private static void pass(final Socket from, final Socket to) {
    try {
      from.getInputStream().transferTo(to.getOutputStream());
    } catch (final IOException e) {
      // Broken
    } finally {
      closeQuietly(from);
      closeQuietly(to);
    }
  }

  private static void closeQuietly(final Socket socket) {
    try {
      socket.close();
    } catch (final IOException e) {
      // Closed enough
    }
  }

  @Override
  public void close() throws IOException {
    serverSocket.close();
    breakDown();
  }
}
