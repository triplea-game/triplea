package org.triplea.game.server;

import com.google.common.annotations.VisibleForTesting;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.triplea.game.server.relay.GameRelayEnvelope;
import org.triplea.game.server.relay.GameRelayRouter;
import org.triplea.http.client.lobby.game.relay.JoinPassVerifier;
import org.triplea.web.socket.ConnectionLimits;
import org.triplea.web.socket.GenericWebSocket;
import org.triplea.web.socket.StandaloneWebsocketServer;
import org.triplea.web.socket.WebSocketMessagingBus;

/**
 * A websocket server that passes game messages between the members of a game (see {@link
 * GameRelayRouter}). A player who hosts a game runs one in-process and joins it like any client;
 * {@link RelayServerMain} runs one on its own.
 */
@Slf4j
public class GameRelayServer {
  private static final ConnectionLimits LIMITS =
      ConnectionLimits.builder()
          // Room for some 200 games, and an end to what a flood of connections can take up
          .maxConnections(1000)
          // Everybody at a LAN party can be behind one router
          .maxConnectionsPerClient(Integer.MAX_VALUE)
          // Joining takes well under a second, so few do it at the same time
          .maxStrangers(200)
          // Enough for everyone behind one router to join at the same moment
          .maxStrangersPerClient(20)
          // Several times the size of a JOIN
          .maxStrangerMessageBytes(8 * 1024)
          // As long as our client waits to be let in
          .admissionTimeout(Duration.ofSeconds(20))
          .build();

  /**
   * For relays that many games share. It covers eight players behind one address who are in two
   * games each and all lose their connections at once.
   */
  private static final int MAX_CONNECTIONS_PER_CLIENT = 30;

  private final StandaloneWebsocketServer standaloneWebsocketServer;
  private final InetSocketAddress bindAddress;
  private final GameRelayRouter router;

  public static URI createLocalhostConnectionUri(final int port) {
    return URI.create("ws://localhost:" + port);
  }

  /**
   * Constructs a relay bound to the given port on all interfaces.
   *
   * @param port The local port that the relay server will open to accept connections.
   */
  public GameRelayServer(final int port) {
    this(new InetSocketAddress(port));
  }

  /** Constructs a relay that listens only on the given address, and that anyone may join. */
  public GameRelayServer(final InetSocketAddress bindAddress) {
    this(bindAddress, new GameRelayRouter(), LIMITS, Set.of());
  }

  /**
   * Constructs a relay for many unrelated games, which admits only players with a pass from the
   * lobby.
   *
   * @param trustedProxies The reverse proxies in front of the relay, if any; see {@link
   *     StandaloneWebsocketServer}.
   */
  public GameRelayServer(
      final InetSocketAddress bindAddress,
      final JoinPassVerifier passVerifier,
      final Set<InetAddress> trustedProxies) {
    this(
        bindAddress,
        new GameRelayRouter(passVerifier),
        LIMITS.toBuilder().maxConnectionsPerClient(MAX_CONNECTIONS_PER_CLIENT).build(),
        trustedProxies);
  }

  private GameRelayServer(
      final InetSocketAddress bindAddress,
      final GameRelayRouter router,
      final ConnectionLimits limits,
      final Set<InetAddress> trustedProxies) {
    this.bindAddress = bindAddress;
    this.router = router;
    final WebSocketMessagingBus webSocketMessagingBus = new WebSocketMessagingBus();
    webSocketMessagingBus.addMessageListener(
        GameRelayEnvelope.TYPE,
        context ->
            router.handleMessage(
                context.getSenderSession(), context.getMessage(), context.getReceivedLength()));
    webSocketMessagingBus.addSessionDisconnectListener(
        (bus, session) -> router.onDisconnect(session));
    final GenericWebSocket genericWebSocket = new GenericWebSocket(webSocketMessagingBus);
    standaloneWebsocketServer =
        new StandaloneWebsocketServer(genericWebSocket, bindAddress, limits, trustedProxies);
  }

  /**
   * Starts the relay and waits until it accepts connections.
   *
   * @throws IOException If the relay cannot listen on its port, eg: the port is already in use.
   */
  public void start() throws IOException {
    standaloneWebsocketServer.startAndAwaitBind();
    log.info("Game Relay Server started on: {}", bindAddress);
  }

  /** The port the relay listens on, which the system picks if the relay was given port 0. */
  public int getPort() {
    return standaloneWebsocketServer.getPort();
  }

  /** Waits until the relay has ended, by {@link #stop} or after an error. */
  public void awaitEnd() throws InterruptedException {
    standaloneWebsocketServer.awaitEnd();
  }

  /** See {@link GameRelayRouter#banFromAllGames}. */
  public void banFromAllGames(final InetAddress address) {
    router.banFromAllGames(address);
  }

  /** Refuses new games from now on, so that the relay can be stopped once the current ones end. */
  public void startDraining() {
    router.startDraining();
  }

  public boolean isDraining() {
    return router.isDraining();
  }

  public int gameCount() {
    return router.gameCount();
  }

  /**
   * Halts the relay server and frees up the occupied network port. Note, the shutdown is async and
   * can be slow.
   */
  public void stop() {
    standaloneWebsocketServer.shutdown();
  }

  @VisibleForTesting
  int memberCount(final String gameId) {
    return router.memberCount(gameId);
  }
}
