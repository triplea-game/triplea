package org.triplea.web.socket;

import com.google.gson.Gson;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import org.java_websocket.enums.Opcode;
import org.java_websocket.framing.CloseFrame;
import org.java_websocket.framing.Framedata;
import org.java_websocket.framing.FramedataImpl1;
import org.triplea.http.client.web.socket.messages.WebSocketMessage;

/** Speaks websocket one frame at a time, to misbehave in ways that a client library does not. */
class RawWebsocketClient implements Closeable {
  private final Socket socket = new Socket();
  private final DataInputStream in;
  private final DataOutputStream out;

  RawWebsocketClient(final int port) throws IOException {
    this(port, "");
  }

  /**
   * @param extraHeaders Sent with the handshake, each ending with CR LF.
   */
  RawWebsocketClient(final int port, final String extraHeaders) throws IOException {
    // Small, so that a large message from the server cannot vanish into the network's buffers.
    socket.setReceiveBufferSize(64 * 1024);
    socket.setSoTimeout(10_000);
    socket.connect(new InetSocketAddress("localhost", port));
    in = new DataInputStream(new SilenceIsFailure(socket.getInputStream()));
    out = new DataOutputStream(socket.getOutputStream());
    out.write(
        """
        GET / HTTP/1.1\r
        Host: localhost\r
        Upgrade: websocket\r
        Connection: Upgrade\r
        Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r
        Sec-WebSocket-Version: 13\r
        %s\r
        """
            .formatted(extraHeaders)
            .getBytes(StandardCharsets.UTF_8));
    final StringBuilder response = new StringBuilder();
    while (response.indexOf("\r\n\r\n") < 0) {
      response.append((char) in.readUnsignedByte());
    }
    if (!response.toString().startsWith("HTTP/1.1 101 ")) {
      socket.close();
      throw new IOException("Handshake refused: " + response);
    }
  }

  /**
   * Fails the test if nothing arrives in time. As an {@link IOException}, that would look like a
   * connection that the server has closed.
   */
  private static final class SilenceIsFailure extends FilterInputStream {
    SilenceIsFailure(final InputStream in) {
      super(in);
    }

    @Override
    public int read() throws IOException {
      try {
        return super.read();
      } catch (final SocketTimeoutException e) {
        throw new AssertionError("The connection is open, but the server sends nothing", e);
      }
    }

    @Override
    public int read(final byte[] bytes, final int offset, final int length) throws IOException {
      try {
        return super.read(bytes, offset, length);
      } catch (final SocketTimeoutException e) {
        throw new AssertionError("The connection is open, but the server sends nothing", e);
      }
    }
  }

  void sendFrame(final Opcode opcode, final boolean fin, final byte[] payload) throws IOException {
    sendFrameHeader(opcode, fin, payload.length);
    out.write(payload);
  }

  void sendMessage(final WebSocketMessage message) throws IOException {
    final String json = new Gson().toJson(message.toEnvelope());
    sendFrame(Opcode.TEXT, true, json.getBytes(StandardCharsets.UTF_8));
  }

  /** Announces a payload without sending it. */
  void sendFrameHeader(final Opcode opcode, final boolean fin, final long payloadLength)
      throws IOException {
    final int maskBit = 0x80;
    final ByteBuffer header = ByteBuffer.allocate(14);
    header.put((byte) ((fin ? 0x80 : 0) | opcodeNumber(opcode)));
    if (payloadLength <= 125) {
      header.put((byte) (maskBit | payloadLength));
    } else {
      header.put((byte) (maskBit | 127)).putLong(payloadLength);
    }
    // A mask of zeros leaves the payload as it is.
    header.putInt(0);
    out.write(header.array(), 0, header.position());
  }

  /** Sends a byte of the payload that the last frame header announced. */
  void sendPayloadByte() throws IOException {
    out.write('x');
  }

  Framedata readFrame() throws IOException {
    final int first = in.readUnsignedByte();
    final int shortLength = in.readUnsignedByte();
    final int length =
        switch (shortLength) {
          case 126 -> in.readUnsignedShort();
          case 127 -> Math.toIntExact(in.readLong());
          default -> shortLength;
        };
    final FramedataImpl1 frame = FramedataImpl1.get(opcode(first & 0x0F));
    frame.setFin((first & 0x80) != 0);
    frame.setPayload(ByteBuffer.wrap(in.readNBytes(length)));
    return frame;
  }

  int readCloseCode() throws IOException {
    Framedata frame = readFrame();
    while (frame.getOpcode() != Opcode.CLOSING) {
      frame = readFrame();
    }
    return ((CloseFrame) frame).getCloseCode();
  }

  private static int opcodeNumber(final Opcode opcode) {
    return switch (opcode) {
      case CONTINUOUS -> 0;
      case TEXT -> 1;
      case BINARY -> 2;
      case CLOSING -> 8;
      case PING -> 9;
      case PONG -> 10;
    };
  }

  private static Opcode opcode(final int number) {
    for (final Opcode opcode : Opcode.values()) {
      if (opcodeNumber(opcode) == number) {
        return opcode;
      }
    }
    throw new IllegalArgumentException("Unknown opcode: " + number);
  }

  @Override
  public void close() throws IOException {
    socket.close();
  }
}
