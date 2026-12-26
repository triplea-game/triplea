package org.triplea.http.client.web.socket;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketException;
import javax.net.SocketFactory;

/**
 * The default socket factory, with {@code TCP_NODELAY} set on every socket it makes.
 *
 * <p>Sockets from the default factory hold a small message back until the other end has confirmed
 * the one before it, which can take 40 milliseconds. A game sends thousands of small messages, so
 * the waits add up. OkHttp has no setting for this, and it skips event listeners and network
 * interceptors for websockets, which leaves the factory as the place to reach the socket.
 *
 * <p>What differs from the default factory, and why:
 *
 * <ul>
 *   <li>{@link #createSocket()} is the only method OkHttp calls. It sets the option before OkHttp
 *       connects the socket, and the option stays set after that.
 *   <li>The other methods are here because {@link SocketFactory} declares them abstract. They set
 *       the option too, so that no socket from this factory has the delay.
 *   <li>The default factory still makes the sockets, so nothing else about them changes.
 * </ul>
 */
class NoDelaySocketFactory extends SocketFactory {
  private final SocketFactory defaultFactory = SocketFactory.getDefault();

  private static Socket withoutDelay(final Socket socket) throws SocketException {
    socket.setTcpNoDelay(true);
    return socket;
  }

  @Override
  public Socket createSocket() throws IOException {
    return withoutDelay(defaultFactory.createSocket());
  }

  @Override
  public Socket createSocket(final String host, final int port) throws IOException {
    return withoutDelay(defaultFactory.createSocket(host, port));
  }

  @Override
  public Socket createSocket(
      final String host, final int port, final InetAddress localHost, final int localPort)
      throws IOException {
    return withoutDelay(defaultFactory.createSocket(host, port, localHost, localPort));
  }

  @Override
  public Socket createSocket(final InetAddress host, final int port) throws IOException {
    return withoutDelay(defaultFactory.createSocket(host, port));
  }

  @Override
  public Socket createSocket(
      final InetAddress host, final int port, final InetAddress localHost, final int localPort)
      throws IOException {
    return withoutDelay(defaultFactory.createSocket(host, port, localHost, localPort));
  }
}
