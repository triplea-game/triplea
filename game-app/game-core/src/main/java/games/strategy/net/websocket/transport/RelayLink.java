package games.strategy.net.websocket.transport;

import com.google.common.base.Strings;
import com.google.gson.Gson;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.annotation.Nullable;
import lombok.extern.slf4j.Slf4j;
import org.triplea.game.server.relay.GameRelayEnvelope;
import org.triplea.game.server.relay.RelayControl.ReceivedPayload;
import org.triplea.game.server.relay.RelayControl.ResumePayload;
import org.triplea.game.server.relay.RelayControl.WelcomePayload;
import org.triplea.game.server.relay.SentMessages;
import org.triplea.http.client.web.socket.GenericWebSocketClient;
import org.triplea.java.Interruptibles;
import org.triplea.util.ExitStatus;

/**
 * Our end of the way to the relay, over one connection after the other. If a connection breaks, the
 * relay keeps our place for a minute. This then connects again, and each end sends what the other
 * has missed, so every envelope still arrives once and in order.
 */
@Slf4j
final class RelayLink {
  private static final Gson GSON = new Gson();

  /** Not longer than the relay keeps our place. */
  private static final Duration MAX_INTERRUPTION = Duration.ofMinutes(1);

  /** How long an interruption goes unmentioned, as most are over sooner. */
  private static final Duration UNNOTICED = Duration.ofSeconds(5);

  private static final Duration RETRY_INTERVAL = Duration.ofSeconds(1);

  /** Longer than {@link GenericWebSocketClient} takes for its two attempts to connect. */
  private static final Duration ATTEMPT_TIMEOUT = Duration.ofSeconds(15);

  /** Room for a few saved games, which only a host sends. */
  private static final long MAX_KEPT_LENGTH = 40 * 1024 * 1024;

  /** How much may arrive before we confirm it. */
  private static final long MAX_UNCONFIRMED_LENGTH = 64 * 1024;

  /** Added to the length of each message, so that many small ones are confirmed too. */
  private static final int OVERHEAD = 200;

  /** Those whose relay may not know yet that we leave. */
  private static final Set<RelayLink> openLinks = ConcurrentHashMap.newKeySet();

  /** How long the program waits for that before it exits. */
  private static final Duration GOODBYE_TIMEOUT = Duration.ofSeconds(1);

  static {
    ExitStatus.addExitAction(RelayLink::leaveBeforeExit);
  }

  private final URI relayUri;
  private final Events events;

  /** Held while an envelope is handled. Taken before {@link #sendLock}, never after it. */
  private final Object receiveLock = new Object();

  private final Object sendLock = new Object();

  /** The latest one. Changed only with both locks held, and not after {@link #closed} is set. */
  private volatile Connection connection;

  // Guarded by receiveLock
  /** Null until the relay has let us in. */
  @Nullable private String resumeToken;

  private long received = 0;
  private long unconfirmedLength = 0;

  // Guarded by sendLock
  private final SentMessages<GameRelayEnvelope> sent = new SentMessages<>(MAX_KEPT_LENGTH);

  /** Whether envelopes have to wait until the relay lets us go on. */
  private boolean interrupted = false;

  private boolean closed = false;

  interface Events {
    /** Called for one envelope at a time. */
    void received(GameRelayEnvelope envelope);

    /** The connection broke some seconds ago, and is not back yet. */
    void interrupted();

    /** Follows each {@link #interrupted}, unless the connection is {@link #lost}. */
    void restored();

    /**
     * There is no way back into the game. Called at most once, and not after {@link #shutdown}.
     *
     * @param reason Empty if nobody gave one.
     */
    void lost(String reason);
  }

  private final class Connection {
    final GenericWebSocketClient client;

    /** Done once envelopes go over this connection. Fails if it ends before that. */
    final CompletableFuture<Void> ready = new CompletableFuture<>();

    Connection() {
      client =
          GenericWebSocketClient.builder()
              .websocketUri(relayUri)
              .errorHandler(error -> onEnded(this, error, ready.isDone()))
              .headers(Map.of())
              .terminateWhenLost(true)
              .build();
      client.addListener(GameRelayEnvelope.TYPE, envelope -> onEnvelope(this, envelope));
      // The relay gives a reason whenever it closes a connection
      client.addConnectionTerminatedListener(reason -> onEnded(this, reason, !reason.isEmpty()));
      client.addConnectionClosedListener(
          () -> {
            if (this == connection) {
              openLinks.remove(RelayLink.this);
            }
          });
    }
  }

  RelayLink(final URI relayUri, final Events events) {
    this.relayUri = relayUri;
    this.events = events;
  }

  /** Connects, and asks the relay to let us in. */
  void join(final GameRelayEnvelope join) {
    openLinks.add(this);
    synchronized (receiveLock) {
      synchronized (sendLock) {
        connection = new Connection();
        connection.ready.complete(null);
        connection.client.connect();
        connection.client.sendMessage(join);
      }
    }
  }

  /** Sends an envelope, now or when the connection is back. */
  void send(final GameRelayEnvelope envelope) {
    synchronized (sendLock) {
      if (closed) {
        return;
      }
      if (envelope.isKept()) {
        sent.add(envelope, length(envelope));
      }
      if (!interrupted) {
        connection.client.sendMessage(envelope);
      }
    }
  }

  private static long length(final GameRelayEnvelope envelope) {
    return OVERHEAD + Strings.nullToEmpty(envelope.payload()).length();
  }

  boolean isOpen() {
    synchronized (sendLock) {
      return !closed && !interrupted && connection.client.isOpen();
    }
  }

  /** Without a goodbye, the others would wait for us as if our connection had broken. */
  private static void leaveBeforeExit() {
    openLinks.forEach(RelayLink::shutdown);
    final long start = System.nanoTime();
    while (!openLinks.isEmpty() && System.nanoTime() - start < GOODBYE_TIMEOUT.toNanos()) {
      Interruptibles.sleep(10);
    }
  }

  /** Leaves the game. */
  void shutdown() {
    close();
    connection.client.shutdown();
  }

  /** Returns whether it was open. */
  private boolean close() {
    synchronized (sendLock) {
      final boolean wasOpen = !closed;
      closed = true;
      // Ends the wait for a new connection
      connection.ready.complete(null);
      return wasOpen;
    }
  }

  private boolean isClosed() {
    synchronized (sendLock) {
      return closed;
    }
  }

  private void onEnvelope(final Connection from, final GameRelayEnvelope envelope) {
    synchronized (receiveLock) {
      if (from != connection) {
        // It broke, and the relay will send this again
        return;
      }
      switch (Strings.nullToEmpty(envelope.type())) {
        case GameRelayEnvelope.TYPE_RECEIVED -> {
          final long count = GSON.fromJson(envelope.payload(), ReceivedPayload.class).received();
          synchronized (sendLock) {
            sent.confirm(count);
          }
        }
        case GameRelayEnvelope.TYPE_RESUMED ->
            goOnAfter(GSON.fromJson(envelope.payload(), ReceivedPayload.class).received());
        case GameRelayEnvelope.TYPE_WELCOME -> {
          resumeToken = GSON.fromJson(envelope.payload(), WelcomePayload.class).resumeToken();
          events.received(envelope);
        }
        default -> {
          if (envelope.isKept()) {
            countReceived(envelope);
          }
          events.received(envelope);
        }
      }
    }
  }

  private void countReceived(final GameRelayEnvelope envelope) {
    received++;
    unconfirmedLength += length(envelope);
    if (unconfirmedLength > MAX_UNCONFIRMED_LENGTH) {
      unconfirmedLength = 0;
      send(control(GameRelayEnvelope.TYPE_RECEIVED, new ReceivedPayload(received)));
    }
  }

  private static GameRelayEnvelope control(final String type, final Object payload) {
    return new GameRelayEnvelope(null, null, null, type, GSON.toJson(payload));
  }

  /**
   * @param forGood Whether connecting again is of no use.
   */
  private void onEnded(final Connection ended, final String reason, final boolean forGood) {
    final boolean lost;
    synchronized (receiveLock) {
      synchronized (sendLock) {
        if (closed || ended != connection) {
          return;
        }
        lost = forGood || resumeToken == null;
        if (!lost) {
          interrupted = true;
          if (ended.ready.completeExceptionally(new IOException(reason))) {
            // The thread that waits for this connection tries the next one
            return;
          }
        }
      }
    }
    if (lost) {
      lose(reason);
    } else {
      log.info("The connection to the game relay broke, connecting again");
      Thread.ofVirtual().name("relay-resume").start(this::resume);
    }
  }

  private void lose(final String reason) {
    if (close()) {
      openLinks.remove(this);
      events.lost(reason);
    }
  }

  private void resume() {
    final long start = System.nanoTime();
    boolean mentioned = false;
    while (!connectAgain()) {
      final Duration duration = Duration.ofNanos(System.nanoTime() - start);
      if (duration.compareTo(MAX_INTERRUPTION) > 0) {
        lose("");
        return;
      }
      if (!mentioned && !isClosed() && duration.compareTo(UNNOTICED) > 0) {
        mentioned = true;
        events.interrupted();
      }
      Interruptibles.sleep(RETRY_INTERVAL.toMillis());
    }
    if (mentioned && !isClosed()) {
      events.restored();
    }
  }

  /** Returns whether to stop trying: we can go on, or have left the game. */
  private boolean connectAgain() {
    final Connection next = new Connection();
    synchronized (receiveLock) {
      synchronized (sendLock) {
        // The relay's answer can come right after we stopped waiting for it
        if (closed || !interrupted) {
          return true;
        }
        // A goodbye would give up our place, if the relay let this connection go on with it
        connection.client.abort();
        connection = next;
        next.client.connect();
        next.client.sendMessage(
            control(GameRelayEnvelope.TYPE_RESUME, new ResumePayload(resumeToken, received)));
      }
    }
    try {
      next.ready.get(ATTEMPT_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
      return true;
    } catch (final ExecutionException | TimeoutException e) {
      log.info("Could not connect to the game relay again: {}", e.toString());
      return false;
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      return true;
    }
  }

  /** Sends what the relay has missed. */
  private void goOnAfter(final long receivedByRelay) {
    synchronized (sendLock) {
      if (!interrupted) {
        return;
      }
      final List<GameRelayEnvelope> missed = sent.getAllAfter(receivedByRelay).orElse(null);
      if (missed != null) {
        sent.confirm(receivedByRelay);
        missed.forEach(connection.client::sendMessage);
        interrupted = false;
        connection.ready.complete(null);
        return;
      }
    }
    lose("");
  }
}
