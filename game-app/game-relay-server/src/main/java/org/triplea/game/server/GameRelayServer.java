package org.triplea.game.server;

import com.google.common.annotations.VisibleForTesting;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import lombok.extern.slf4j.Slf4j;
import org.triplea.game.server.relay.GameRelayEnvelope;
import org.triplea.game.server.relay.GameRelayRouter;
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

  /** Constructs a relay that listens only on the given address. */
  public GameRelayServer(final InetSocketAddress bindAddress) {
    this.bindAddress = bindAddress;
    final WebSocketMessagingBus webSocketMessagingBus = new WebSocketMessagingBus();
    router = new GameRelayRouter();
    webSocketMessagingBus.addMessageListener(
        GameRelayEnvelope.TYPE,
        context -> router.handleMessage(context.getSenderSession(), context.getMessage()));
    webSocketMessagingBus.addSessionDisconnectListener(
        (bus, session) -> router.onDisconnect(session));
    final GenericWebSocket genericWebSocket =
        new GenericWebSocket(webSocketMessagingBus, router::isIpBanned);
    standaloneWebsocketServer = new StandaloneWebsocketServer(genericWebSocket, bindAddress);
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
