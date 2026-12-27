package org.triplea.game.server;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.net.InetAddresses;
import feign.FeignException;
import java.net.InetAddress;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import lombok.extern.slf4j.Slf4j;
import org.triplea.http.client.HttpClientConstants;
import org.triplea.http.client.HttpHeaders;
import org.triplea.http.client.lobby.LobbyConstants;
import org.triplea.http.client.lobby.game.relay.RelayKeepAlive;
import org.triplea.http.client.lobby.web.socket.messages.envelopes.remote.actions.PlayerBannedMessage;
import org.triplea.http.client.web.socket.GenericWebSocketClient;
import org.triplea.http.client.web.socket.WebsocketPaths;

/**
 * Registers a relay server with the lobby, and hears from the lobby who got banned. Keeps trying
 * for as long as the relay runs, whether the lobby is down or refuses. Logs the result of a
 * keep-alive only when it changes.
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
  private final Consumer<InetAddress> onBan;
  private final RelayLobbyClient lobbyClient;
  private final URI banConnectionUri;
  private final Map<String, String> headers;
  private final Duration keepAliveInterval;
  private final ScheduledExecutorService executor =
      Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().factory());

  // The rest is used by the executor's thread only.

  /** HTTP status of the last keep-alive, or -1 if there was no answer. */
  private int lastStatus = 0;

  private Instant nextKeepAlive = Instant.MIN;

  /** Null until the lobby has answered, and after an error that the client does not go on from. */
  @Nullable private GenericWebSocketClient banConnection;

  /**
   * @param relayState What to tell the lobby about the relay; asked before each keep-alive.
   * @param onBan Called with the address of each player whom the lobby bans.
   */
  LobbyLink(
      final URI lobbyUri,
      final String secret,
      final Supplier<RelayKeepAlive> relayState,
      final Consumer<InetAddress> onBan) {
    this(lobbyUri, secret, relayState, onBan, KEEP_ALIVE_INTERVAL);
  }

  @VisibleForTesting
  LobbyLink(
      final URI lobbyUri,
      final String secret,
      final Supplier<RelayKeepAlive> relayState,
      final Consumer<InetAddress> onBan,
      final Duration keepAliveInterval) {
    this.relayState = relayState;
    this.onBan = onBan;
    this.keepAliveInterval = keepAliveInterval;
    headers =
        Map.of(
            HttpHeaders.VERSION_HEADER,
            HttpClientConstants.CLIENT_VERSION,
            // The lobby bans by system id too. A random one can't be the id of a banned player,
            // as a fixed one could: players choose what they send.
            SYSTEM_ID_HEADER,
            UUID.randomUUID().toString(),
            HttpHeaders.RELAY_SECRET_HEADER,
            secret);
    lobbyClient = RelayLobbyClient.newClient(lobbyUri, headers);
    banConnectionUri = lobbyUri.resolve(WebsocketPaths.GAME_CONNECTIONS);
  }

  void start() {
    executor.scheduleWithFixedDelay(
        this::checkLink, 0, keepAliveInterval.toMillis(), TimeUnit.MILLISECONDS);
  }

  /** Tells the lobby the relay's state soon, rather than when the next keep-alive is due. */
  void sendKeepAliveNow() {
    executor.execute(this::sendKeepAlive);
  }

  @VisibleForTesting
  void stop() throws InterruptedException {
    executor.shutdownNow();
    // It may just be connecting.
    executor.awaitTermination(10, TimeUnit.SECONDS);
    if (banConnection != null) {
      banConnection.shutdown();
    }
  }

  private void checkLink() {
    try {
      if (!Instant.now().isBefore(nextKeepAlive)) {
        sendKeepAlive();
      }
      if (lastStatus == OK && banConnection == null) {
        banConnection = connectForBans();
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

  /** Once it was open, the client connects again by itself, unless the lobby banned our address. */
  private GenericWebSocketClient connectForBans() {
    final GenericWebSocketClient client =
        GenericWebSocketClient.builder()
            .websocketUri(banConnectionUri)
            .headers(headers)
            .errorHandler(this::dropBanConnection)
            .build();
    client.addConnectionTerminatedListener(this::dropBanConnection);
    client.addListener(PlayerBannedMessage.TYPE, message -> handleBan(message.getIpAddress()));
    client.connect();
    return client;
  }

  /** Has the next check connect anew. */
  private void dropBanConnection(final String problem) {
    if (executor.isShutdown()) {
      return;
    }
    log.info("Not told of the lobby's bans, still trying: {}", problem);
    executor.execute(
        () -> {
          if (banConnection != null) {
            banConnection.shutdown();
            banConnection = null;
          }
        });
  }

  private void handleBan(final String ipAddress) {
    log.info("The lobby banned {}", ipAddress);
    onBan.accept(InetAddresses.forString(ipAddress));
  }
}
