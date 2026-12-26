package org.triplea.web.socket;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Queue;
import javax.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.java_websocket.WebSocket;
import org.java_websocket.enums.Opcode;
import org.java_websocket.exceptions.WebsocketNotConnectedException;
import org.java_websocket.framing.CloseFrame;
import org.triplea.java.Interruptibles;

/**
 * Sends messages to one connection in order, a fragment at a time. The library puts keep-alive
 * pings and pongs behind all data that is already queued, and both ends drop a connection whose
 * pong is late. Queueing little at a time lets those through while a slow peer receives a large
 * message.
 *
 * <p>Disconnects a peer that is hopelessly behind, or does not read at all.
 */
@Slf4j
@RequiredArgsConstructor
class PacedSender {
  /** Bytes per fragment, and roughly the most data that is queued in the library at once. */
  private static final int FRAGMENT_LENGTH = 64 * 1024;

  /**
   * Room for two messages of the largest size. At 1 Mbit/s, this much takes more than four minutes.
   */
  static final long MAX_WAITING_BYTES = 33 * 1024 * 1024;

  /** The longest that a line can be interrupted, or take for one fragment. */
  private static final Duration MAX_STALL = Duration.ofSeconds(60);

  /** How long the messages from before a close can still be sent. */
  private static final Duration CLOSE_PATIENCE = Duration.ofSeconds(2);

  private static final int MIN_POLL_MILLIS = 5;
  private static final int MAX_POLL_MILLIS = 100;

  private final WebSocket webSocket;
  private final Duration maxStall;

  private record Close(int code, String reason, long deadlineNanos) {}

  /** While a thread is sending, the first one is what it sends. */
  private final Queue<OutgoingMessage> waiting = new ArrayDeque<>();

  private long waitingBytes = 0;

  /** Whether a thread is working through {@link #waiting}. */
  private boolean sending = false;

  /** Null until the connection is to be closed. From then on, no message is taken. */
  @Nullable private volatile Close close = null;

  /** Bytes that were queued since the library's queue was last seen empty. */
  private int unflushedBytes = 0;

  PacedSender(final WebSocket webSocket) {
    this(webSocket, MAX_STALL);
  }

  /** Queues the message and returns; it is dropped if the connection closes before it is sent. */
  void send(final OutgoingMessage message) {
    if (!add(message)) {
      abort("Your connection is too slow for this game");
    }
  }

  private synchronized boolean add(final OutgoingMessage message) {
    final boolean isBehind =
        !waiting.isEmpty() && waitingBytes + message.size() > MAX_WAITING_BYTES;
    if (close != null || isBehind) {
      return false;
    }
    waiting.add(message);
    waitingBytes += message.size();
    if (!sending) {
      sending = true;
      Thread.startVirtualThread(this::sendWaiting);
    }
    return true;
  }

  /** Closes the connection once earlier messages are sent, or after two seconds. */
  void close(final int code, final String reason) {
    synchronized (this) {
      if (close != null) {
        return;
      }
      close = new Close(code, reason, System.nanoTime() + CLOSE_PATIENCE.toNanos());
      if (sending) {
        return;
      }
    }
    webSocket.close(code, reason);
  }

  /**
   * Drops all messages, and closes the connection from another thread, since closing takes the
   * connection's lock. Does nothing but drop the messages if the connection is closing already.
   */
  synchronized void abort(final String reason) {
    final Close earlier = close;
    close =
        new Close(
            earlier == null ? CloseFrame.POLICY_VALIDATION : earlier.code,
            earlier == null ? reason : earlier.reason,
            System.nanoTime());
    waiting.clear();
    waitingBytes = 0;
    if (!sending) {
      sending = true;
      Thread.startVirtualThread(this::sendWaiting);
    }
  }

  private void sendWaiting() {
    for (OutgoingMessage next = peek(); next != null; next = peek()) {
      try {
        sendInFragments(next);
      } catch (final WebsocketNotConnectedException e) {
        log.debug("Dropping message to a connection that has closed", e);
      }
      remove(next);
    }
    final Close requested = close;
    if (requested != null) {
      webSocket.close(requested.code, requested.reason);
    }
  }

  private synchronized @Nullable OutgoingMessage peek() {
    final OutgoingMessage next = waiting.peek();
    sending = next != null;
    return next;
  }

  /** Does nothing if the message was dropped while it was sent. */
  private synchronized void remove(final OutgoingMessage sent) {
    if (waiting.peek() == sent) {
      waiting.remove();
      waitingBytes -= sent.size();
    }
  }

  private void sendInFragments(final OutgoingMessage message) {
    int start = 0;
    do {
      awaitRoomInQueue();
      if (isOutOfTime()) {
        return;
      }
      final int end = message.endOfPart(start, FRAGMENT_LENGTH);
      webSocket.sendFragmentedFrame(Opcode.TEXT, message.part(start, end), end == message.length());
      unflushedBytes += end - start;
      start = end;
    } while (start < message.length());
  }

  /** Whether the connection must close now, even in the middle of a message. */
  private boolean isOutOfTime() {
    final Close requested = close;
    return requested != null && System.nanoTime() - requested.deadlineNanos >= 0;
  }

  private void awaitRoomInQueue() {
    if (unflushedBytes < FRAGMENT_LENGTH) {
      return;
    }
    final long start = System.nanoTime();
    int pauseMillis = MIN_POLL_MILLIS;
    // The library has no callback for a queue that has emptied.
    while (webSocket.hasBufferedData() && webSocket.isOpen() && !isOutOfTime()) {
      if (System.nanoTime() - start > maxStall.toNanos()) {
        abort("Your connection was interrupted for too long");
      }
      Interruptibles.sleep(pauseMillis);
      pauseMillis = Math.min(2 * pauseMillis, MAX_POLL_MILLIS);
    }
    unflushedBytes = 0;
  }
}
