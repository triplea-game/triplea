package org.triplea.game.server;

import com.google.common.annotations.VisibleForTesting;
import feign.FeignException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.triplea.http.client.HttpClientConstants;
import org.triplea.http.client.HttpHeaders;
import org.triplea.http.client.lobby.LobbyConstants;
import org.triplea.http.client.lobby.game.relay.RelayKeepAlive;

/**
 * Registers a relay server with the lobby. Keeps trying for as long as the relay runs, whether the
 * lobby is down or refuses. Logs only when something changes.
 */
@Slf4j
class LobbyLink {
  /** Lets two keep-alives get lost before the lobby forgets the relay. */
  private static final Duration KEEP_ALIVE_INTERVAL =
      Duration.ofSeconds(LobbyConstants.KEEP_ALIVE_SECONDS / 4);

  /** The one that the lobby reads; {@link HttpHeaders#SYSTEM_ID_HEADER} is another. */
  private static final String SYSTEM_ID_HEADER = "System-Id-Header";

  private static final int OK = 200;
  private static final int FORBIDDEN = 403;

  private final Supplier<RelayKeepAlive> relayState;
  private final RelayLobbyClient lobbyClient;
  private final Duration keepAliveInterval;
  private final ScheduledExecutorService executor =
      Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().factory());

  // The rest is used by the executor's thread only.

  /** HTTP status of the last keep-alive, or -1 if there was no answer. */
  private int lastStatus = 0;

  private Instant nextKeepAlive = Instant.MIN;

  /**
   * @param relayState What to tell the lobby about the relay; asked before each keep-alive.
   */
  LobbyLink(final URI lobbyUri, final String secret, final Supplier<RelayKeepAlive> relayState) {
    this(lobbyUri, secret, relayState, KEEP_ALIVE_INTERVAL);
  }

  @VisibleForTesting
  LobbyLink(
      final URI lobbyUri,
      final String secret,
      final Supplier<RelayKeepAlive> relayState,
      final Duration keepAliveInterval) {
    this.relayState = relayState;
    this.keepAliveInterval = keepAliveInterval;
    lobbyClient =
        RelayLobbyClient.newClient(
            lobbyUri,
            Map.of(
                HttpHeaders.VERSION_HEADER,
                HttpClientConstants.CLIENT_VERSION,
                // The lobby bans by system id too. A random one can't be the id of a banned player,
                // as a fixed one could: players choose what they send.
                SYSTEM_ID_HEADER,
                UUID.randomUUID().toString(),
                HttpHeaders.RELAY_SECRET_HEADER,
                secret));
  }

  void start() {
    executor.scheduleWithFixedDelay(
        this::checkLink, 0, keepAliveInterval.toMillis(), TimeUnit.MILLISECONDS);
  }

  @VisibleForTesting
  void stop() {
    executor.shutdownNow();
  }

  private void checkLink() {
    try {
      if (!Instant.now().isBefore(nextKeepAlive)) {
        sendKeepAlive();
      }
    } catch (final RuntimeException e) {
      // The executor would never call again.
      log.error("Error in the connection to the lobby", e);
    }
  }

  private void sendKeepAlive() {
    int status = OK;
    String problem = "";
    try {
      lobbyClient.sendKeepAlive(relayState.get());
    } catch (final FeignException e) {
      status = e.status();
      // The other lines are the page of an nginx whose lobby is down.
      problem = e.getMessage().lines().findFirst().orElse("");
    }
    // A refusal takes a person to end, eg: because of a wrong secret.
    final boolean refused = status >= 400 && status < 500;
    nextKeepAlive = refused ? Instant.now().plus(keepAliveInterval.multipliedBy(12)) : Instant.MIN;
    if (status == lastStatus) {
      return;
    }
    lastStatus = status;
    if (status == OK) {
      // 'relay.sh' in the infrastructure repository waits for this line, to know that a new relay
      // works before it stops the old one.
      log.info("Registered with the lobby");
    } else {
      log.warn(
          "Not registered with the lobby, still trying: {}{}",
          problem,
          status == FORBIDDEN ? " (is the secret the same as the lobby's?)" : "");
    }
  }
}
