package org.triplea.web.socket;

import com.google.common.annotations.VisibleForTesting;
import java.net.InetAddress;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * Bounds what all connections of a server together keep in memory: messages that are still
 * arriving, and messages that their recipients have not taken yet.
 *
 * <p>If that is too much, the client that holds the most loses its largest connection, again and
 * again until there is room. So a client who hoards memory cannot take it from those who don't,
 * however many connections it has.
 */
@RequiredArgsConstructor
class MemoryBudget {
  private final long maxBytes;

  /** Those that hold anything, and have not been cut off. */
  private final Set<Share> shares = new HashSet<>();

  private long usedBytes = 0;

  /** Taken before the budget's own lock. */
  private final Object cutOffLock = new Object();

  /**
   * @param client The address of the connection's client. Asked only while the share holds memory.
   * @param cutOff Disconnects the client. Must release all messages before it returns, and must not
   *     wait for a lock that anyone holds while calling this class.
   */
  Share newShare(final Supplier<InetAddress> client, final Runnable cutOff) {
    return new Share(client, cutOff);
  }

  /** What one connection holds. Guarded by the budget's lock. */
  @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
  final class Share {
    private final Supplier<InetAddress> client;
    private final Runnable cutOff;

    private long receivedBytes = 0;
    private long waitingBytes = 0;
    private boolean closed = false;

    /** States how much of what the client sent is in memory. */
    void setReceived(final long bytes) {
      synchronized (MemoryBudget.this) {
        if (closed) {
          return;
        }
        usedBytes += bytes - receivedBytes;
        receivedBytes = bytes;
        update();
      }
      makeRoom();
    }

    /**
     * Adds a message that waits to be sent. Must be followed by {@link #makeRoom} once cutting off
     * this connection releases the message.
     */
    void hold(final OutgoingMessage message) {
      synchronized (MemoryBudget.this) {
        // Connections that send the same message share the memory.
        if (message.holders++ == 0) {
          usedBytes += message.size();
        }
        waitingBytes += message.size();
        update();
      }
    }

    void release(final OutgoingMessage message) {
      synchronized (MemoryBudget.this) {
        if (--message.holders == 0) {
          usedBytes -= message.size();
        }
        waitingBytes -= message.size();
        update();
      }
    }

    /** Gives back what was received. Messages must be released one by one. */
    void close() {
      synchronized (MemoryBudget.this) {
        closed = true;
        usedBytes -= receivedBytes;
        receivedBytes = 0;
        update();
      }
    }

    /** Cuts off as many connections as it takes to get back within the budget. */
    void makeRoom() {
      MemoryBudget.this.makeRoom();
    }

    private void update() {
      if (closed || totalBytes() == 0) {
        shares.remove(this);
      } else {
        shares.add(this);
      }
    }

    private long totalBytes() {
      return receivedBytes + waitingBytes;
    }
  }

  private void makeRoom() {
    if (!isOverdrawn()) {
      return;
    }
    // By one thread at a time: another could not see yet that the first is making room.
    synchronized (cutOffLock) {
      for (Optional<Share> next = nextToCutOff(); next.isPresent(); next = nextToCutOff()) {
        next.get().close();
        next.get().cutOff.run();
      }
    }
  }

  private synchronized boolean isOverdrawn() {
    return usedBytes > maxBytes;
  }

  private synchronized Optional<Share> nextToCutOff() {
    if (!isOverdrawn()) {
      return Optional.empty();
    }
    final Map<InetAddress, Long> bytesByClient =
        shares.stream()
            .collect(
                Collectors.groupingBy(
                    share -> ClientNetwork.of(share.client.get()),
                    Collectors.summingLong(Share::totalBytes)));
    return shares.stream()
        .max(
            Comparator.<Share>comparingLong(
                    share -> bytesByClient.get(ClientNetwork.of(share.client.get())))
                .thenComparingLong(Share::totalBytes));
  }

  @VisibleForTesting
  synchronized long getUsedBytes() {
    return usedBytes;
  }
}
