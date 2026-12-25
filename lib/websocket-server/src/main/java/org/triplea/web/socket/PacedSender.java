package org.triplea.web.socket;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Queue;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.java_websocket.WebSocket;
import org.java_websocket.enums.Opcode;
import org.java_websocket.exceptions.WebsocketNotConnectedException;
import org.triplea.java.Interruptibles;

/**
 * Sends messages to one connection in order, a fragment at a time. The library puts keep-alive
 * pings and pongs behind all data that is already queued, and both ends drop a connection whose
 * pong is late. Queueing little at a time lets those through while a slow peer receives a large
 * message.
 */
@Slf4j
@RequiredArgsConstructor
class PacedSender {
  /** Characters per fragment, and roughly the most data that is queued in the library at once. */
  private static final int FRAGMENT_LENGTH = 64 * 1024;

  private static final int POLL_INTERVAL_MILLIS = 5;

  private final WebSocket webSocket;

  /** Sends and closes that wait for earlier sends to finish. */
  private final Queue<Runnable> pending = new ArrayDeque<>();

  /** Whether a thread is working through {@link #pending}. */
  private boolean sending = false;

  /** Length of what was queued since the library's queue was last seen empty. */
  private int unflushedLength = 0;

  /** Queues the message and returns; it is dropped if the connection closes before it is sent. */
  synchronized void send(final String text) {
    pending.add(() -> sendInFragments(text));
    if (!sending) {
      sending = true;
      Thread.startVirtualThread(this::runPending);
    }
  }

  /** Closes the connection once earlier messages are sent; at once if there are none. */
  void close(final int code, final String reason) {
    synchronized (this) {
      if (sending) {
        pending.add(() -> webSocket.close(code, reason));
        return;
      }
    }
    webSocket.close(code, reason);
  }

  private void runPending() {
    for (Runnable next = nextPending(); next != null; next = nextPending()) {
      try {
        next.run();
      } catch (final WebsocketNotConnectedException e) {
        log.debug("Dropping message to a connection that has closed", e);
      }
    }
  }

  private synchronized Runnable nextPending() {
    final Runnable next = pending.poll();
    sending = next != null;
    return next;
  }

  private void sendInFragments(final String text) {
    int start = 0;
    do {
      final int end = fragmentEnd(text, start);
      awaitRoomInQueue();
      final byte[] fragment = text.substring(start, end).getBytes(StandardCharsets.UTF_8);
      webSocket.sendFragmentedFrame(Opcode.TEXT, ByteBuffer.wrap(fragment), end == text.length());
      unflushedLength += end - start;
      start = end;
    } while (start < text.length());
  }

  /** Keeps surrogate pairs together, because each fragment is encoded on its own. */
  private static int fragmentEnd(final String text, final int start) {
    final int end = Math.min(text.length(), start + FRAGMENT_LENGTH);
    return end < text.length() && Character.isHighSurrogate(text.charAt(end - 1)) ? end - 1 : end;
  }

  private void awaitRoomInQueue() {
    if (unflushedLength < FRAGMENT_LENGTH) {
      return;
    }
    // The library has no callback for a queue that has emptied.
    while (webSocket.hasBufferedData() && webSocket.isOpen()) {
      Interruptibles.sleep(POLL_INTERVAL_MILLIS);
    }
    unflushedLength = 0;
  }
}
