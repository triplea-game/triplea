package org.triplea.http.client.web.socket;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketException;
import javax.net.SocketFactory;

/**
 * Makes sockets that send each message at once. By default, a small message waits until the other
 * end has confirmed the one before it, which can take 40 milliseconds. A game sends thousands.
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
