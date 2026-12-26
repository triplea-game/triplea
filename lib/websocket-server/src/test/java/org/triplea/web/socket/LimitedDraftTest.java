package org.triplea.web.socket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.java_websocket.WebSocketAdapter;
import org.java_websocket.drafts.Draft;
import org.java_websocket.enums.Opcode;
import org.java_websocket.enums.Role;
import org.java_websocket.exceptions.LimitExceededException;
import org.java_websocket.framing.Framedata;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** How frames are put together from what arrives, and how much memory that takes. */
class LimitedDraftTest {
  private final MemoryBudget budget = new MemoryBudget(Long.MAX_VALUE);
  private final LimitedDraft draft = new LimitedDraft(new Object());

  @BeforeEach
  void setUp() {
    connect(mock(WebSocketAdapter.class), draft);
  }

  private ServerConnection connect(final WebSocketAdapter listener, final LimitedDraft draft) {
    final ServerConnection connection =
        new ServerConnection(
            listener, List.<Draft>of(draft), ConnectionLimitsTest.LIMITS, budget, closed -> {});
    connection.setPeer(new Socket());
    connection.admit();
    draft.setConnection(connection);
    draft.setParseMode(Role.SERVER);
    return connection;
  }

  /** A frame with a mask of zeros, which leaves the payload as it is. */
  private static byte[] frame(final int opcode, final byte[] payload) {
    final ByteBuffer frame = ByteBuffer.allocate(payload.length + 14).put((byte) (0x80 | opcode));
    if (payload.length < 126) {
      frame.put((byte) (0x80 | payload.length));
    } else if (payload.length < 65_536) {
      frame.put((byte) (0x80 | 126)).putShort((short) payload.length);
    } else {
      frame.put((byte) (0x80 | 127)).putLong(payload.length);
    }
    frame.putInt(0).put(payload).flip();
    final byte[] bytes = new byte[frame.remaining()];
    frame.get(bytes);
    return bytes;
  }

  @ParameterizedTest
  @ValueSource(ints = {1, 3, 1000, 16_384, 1_000_000})
  @DisplayName("Frames of all lengths are read, however they are cut up on the way")
  void framesInPieces(final int pieceLength) throws Exception {
    final int[] payloadLengths = {0, 1, 125, 126, 5000, 65_535, 65_536, 200_000};
    final ByteBuffer sent = ByteBuffer.allocate(500_000);
    for (final int length : payloadLengths) {
      sent.put(frame(1, "a".repeat(length).getBytes(StandardCharsets.UTF_8)));
      sent.put(frame(9, "ping".getBytes(StandardCharsets.UTF_8)));
    }
    sent.flip();

    final List<Framedata> frames = new ArrayList<>();
    while (sent.hasRemaining()) {
      final byte[] piece = new byte[Math.min(pieceLength, sent.remaining())];
      sent.get(piece);
      frames.addAll(draft.translateFrame(ByteBuffer.wrap(piece)));
    }

    assertThat(frames.stream().filter(frame -> frame.getOpcode() == Opcode.TEXT))
        .extracting(frame -> frame.getPayloadData().remaining())
        .containsExactlyElementsOf(IntStream.of(payloadLengths).boxed().toList());
    assertThat(frames.stream().filter(frame -> frame.getOpcode() == Opcode.PING)).hasSize(8);
    assertThat(budget.getUsedBytes()).isZero();
  }

  @Test
  @DisplayName("A frame that was announced, but has not arrived, takes up next to no memory")
  void announcedFrame() throws Exception {
    final byte[] header = {(byte) 0x81, (byte) 0xFF, 0, 0, 0, 0, 0, (byte) 0xFF, 0, 0, 0, 0, 0, 0};

    draft.translateFrame(ByteBuffer.wrap(header));

    assertThat(budget.getUsedBytes()).isEqualTo(1024);
  }

  @Test
  @DisplayName("What has arrived of a frame counts, and takes at most twice its size")
  void partOfFrame() throws Exception {
    final byte[] frame = frame(1, new byte[1_000_000]);

    draft.translateFrame(ByteBuffer.wrap(frame, 0, 300_000));

    assertThat(budget.getUsedBytes()).isBetween(300_000L, 600_000L);
  }

  /** Handling a message takes many times its size, so it matters how many are handled at once. */
  @Test
  @DisplayName("Large messages take turns; small ones do not wait for them")
  void largeMessagesTakeTurns() throws Exception {
    final Object turn = new Object();
    final List<Boolean> hadTurn = new ArrayList<>();
    final WebSocketAdapter listener = mock(WebSocketAdapter.class);
    doAnswer(invocation -> hadTurn.add(Thread.holdsLock(turn)))
        .when(listener)
        .onWebsocketMessage(any(), anyString());
    final LimitedDraft reader = new LimitedDraft(turn);
    final ServerConnection connection = connect(listener, reader);

    for (final int length : List.of(1000, 300_000, 1000)) {
      final byte[] message = frame(1, "a".repeat(length).getBytes(StandardCharsets.UTF_8));
      for (final Framedata frame : reader.translateFrame(ByteBuffer.wrap(message))) {
        reader.processFrame(connection, frame);
      }
    }

    assertThat(hadTurn).containsExactly(false, true, false);
  }

  @Test
  @DisplayName("A frame over the limit is refused when it is announced")
  void tooLarge() {
    final byte[] header = {(byte) 0x81, (byte) 0xFF, 0, 0, 0, 0, 1, 0, 0, 1, 0, 0, 0, 0};

    assertThatThrownBy(() -> draft.translateFrame(ByteBuffer.wrap(header)))
        .isInstanceOf(LimitExceededException.class);
  }
}
