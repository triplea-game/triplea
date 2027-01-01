package org.triplea.game.server;

import com.google.gson.Gson;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.triplea.http.client.lobby.game.relay.RelayKeepAlive;
import org.triplea.http.client.lobby.web.socket.messages.envelopes.remote.actions.PlayerBannedMessage;

/**
 * The part of the lobby that relay servers talk to: it takes keep-alives, and sends bans over a
 * websocket on the same port. Written on plain sockets, for want of a test server that does both.
 */
class FakeLobby implements AutoCloseable {
  private static final Gson GSON = new Gson();

  record Request(Map<String, String> headers, String body) {
    RelayKeepAlive keepAlive() {
      return GSON.fromJson(body, RelayKeepAlive.class);
    }
  }

  final List<Request> acceptedKeepAlives = new CopyOnWriteArrayList<>();
  final List<Request> refusedKeepAlives = new CopyOnWriteArrayList<>();
  final List<Request> banConnectionRequests = new CopyOnWriteArrayList<>();
  volatile String secret;

  private final ServerSocket serverSocket;
  private final Thread acceptThread;
  private final List<Socket> connections = new CopyOnWriteArrayList<>();
  private final List<Socket> banConnections = new CopyOnWriteArrayList<>();

  FakeLobby(final int port, final String secret) throws IOException {
    this.secret = secret;
    serverSocket = new ServerSocket(port, 50, InetAddress.getLoopbackAddress());
    acceptThread = Thread.startVirtualThread(this::acceptConnections);
  }

  static int findFreePort() throws IOException {
    try (ServerSocket socket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
      return socket.getLocalPort();
    }
  }

  int port() {
    return serverSocket.getLocalPort();
  }

  int banConnectionCount() {
    return banConnections.size();
  }

  void sendBan(final String ipAddress) throws IOException {
    final byte[] message =
        GSON.toJson(new PlayerBannedMessage(ipAddress).toEnvelope())
            .getBytes(StandardCharsets.UTF_8);
    for (final Socket socket : banConnections) {
      final OutputStream out = socket.getOutputStream();
      // A final text frame with a two-byte length.
      out.write(new byte[] {(byte) 0x81, 126, (byte) (message.length >> 8), (byte) message.length});
      out.write(message);
      out.flush();
    }
  }

  @Override
  public void close() throws IOException, InterruptedException {
    serverSocket.close();
    // The port is in use until then, which matters to a test that restarts the lobby.
    acceptThread.join();
    for (final Socket socket : connections) {
      socket.close();
    }
  }

  private void acceptConnections() {
    while (!serverSocket.isClosed()) {
      try {
        final Socket socket = serverSocket.accept();
        connections.add(socket);
        Thread.startVirtualThread(() -> serve(socket));
      } catch (final IOException e) {
        // Closed by the test.
      }
    }
  }

  private void serve(final Socket socket) {
    try (socket) {
      final DataInputStream in = new DataInputStream(socket.getInputStream());
      final String requestLine = readLine(in);
      final Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
      for (String line = readLine(in); !line.isEmpty(); line = readLine(in)) {
        final int colon = line.indexOf(':');
        headers.put(line.substring(0, colon), line.substring(colon + 1).trim());
      }
      final int bodyLength = Integer.parseInt(headers.getOrDefault("Content-Length", "0"));
      final Request request =
          new Request(headers, new String(in.readNBytes(bodyLength), StandardCharsets.UTF_8));
      switch (requestLine) {
        case "POST /lobby/relays/keep-alive HTTP/1.1" -> answerKeepAlive(socket, request);
        case "GET /lobby/game-connection/ws HTTP/1.1" -> keepBanConnection(socket, in, request);
        default -> write(socket, "404 Not Found", "");
      }
    } catch (final IOException e) {
      // Closed by either end.
    }
  }

  private static String readLine(final DataInputStream in) throws IOException {
    final StringBuilder line = new StringBuilder();
    for (int next = in.readUnsignedByte(); next != '\n'; next = in.readUnsignedByte()) {
      line.append((char) next);
    }
    return line.toString().trim();
  }

  private void answerKeepAlive(final Socket socket, final Request request) throws IOException {
    final boolean accepted = secret.equals(request.headers.get("Relay-Secret"));
    (accepted ? acceptedKeepAlives : refusedKeepAlives).add(request);
    write(
        socket,
        accepted ? "200 OK" : "403 Forbidden",
        "Content-Length: 0\r\nConnection: close\r\n");
  }

  private void keepBanConnection(
      final Socket socket, final DataInputStream in, final Request request) throws IOException {
    final String accept =
        sha1(request.headers.get("Sec-WebSocket-Key") + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11");
    write(
        socket,
        "101 Switching Protocols",
        "Upgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + accept + "\r\n");
    banConnectionRequests.add(request);
    banConnections.add(socket);
    try {
      while (in.read() >= 0) {
        // Whatever the relay sends is of no interest, only when it leaves.
      }
    } finally {
      banConnections.remove(socket);
    }
  }

  private static void write(final Socket socket, final String status, final String headers)
      throws IOException {
    socket
        .getOutputStream()
        .write(("HTTP/1.1 " + status + "\r\n" + headers + "\r\n").getBytes(StandardCharsets.UTF_8));
  }

  private static String sha1(final String text) {
    try {
      return Base64.getEncoder()
          .encodeToString(
              MessageDigest.getInstance("SHA-1").digest(text.getBytes(StandardCharsets.UTF_8)));
    } catch (final NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
