package org.triplea.game.server.relay;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import lombok.RequiredArgsConstructor;

/**
 * What one end of a connection has sent, until the other end confirms it, so that it can be sent
 * again over a new connection. Client and relay number the messages by counting them.
 *
 * <p>If the messages get too large, the oldest are dropped. A connection that breaks before the
 * other end has confirmed those cannot be resumed. Not thread safe.
 *
 * @param <T> The type of a message.
 */
@RequiredArgsConstructor
public final class SentMessages<T> {
  private record Sent<T>(T message, long size) {}

  private final long maxSize;
  private final Queue<Sent<T>> kept = new ArrayDeque<>();
  private long keptSize = 0;

  /** How many messages were sent before the first one that is kept. */
  private long sentBefore = 0;

  public void add(final T message, final long size) {
    kept.add(new Sent<>(message, size));
    keptSize += size;
    while (keptSize > maxSize) {
      dropOldest();
    }
  }

  /**
   * Forgets what the other end has received.
   *
   * @param received How many messages it has received in all.
   */
  public void confirm(final long received) {
    while (sentBefore < received && !kept.isEmpty()) {
      dropOldest();
    }
  }

  /** Returns all messages after the given number of them, or empty if that is not possible. */
  public Optional<List<T>> getAllAfter(final long received) {
    return received < sentBefore || received > sentBefore + kept.size()
        ? Optional.empty()
        : Optional.of(kept.stream().skip(received - sentBefore).map(Sent::message).toList());
  }

  void dropOldest() {
    keptSize -= kept.remove().size;
    sentBefore++;
  }

  long size() {
    return keptSize;
  }
}
