package games.strategy.net.websocket.transport;

import com.google.gson.Gson;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.triplea.game.server.GameRelayServer;
import org.triplea.game.server.relay.GameRelayEnvelope;
import org.triplea.http.client.web.socket.GenericWebSocketClient;
import org.triplea.web.socket.ConnectionLimits;
import org.triplea.web.socket.GenericWebSocket;
import org.triplea.web.socket.StandaloneWebsocketServer;
import org.triplea.web.socket.WebSocketMessagingBus;
import org.triplea.web.socket.WebSocketSession;

/**
 * Sits between one player and a real relay, and so shows the player a relay that is not honest. It
 * passes everything on until a test sets {@link #toPlayer}.
 */
final class TamperingProxy implements AutoCloseable {
  /** What the player gets in place of each envelope from the relay. */
  volatile Function<GameRelayEnvelope, List<GameRelayEnvelope>> toPlayer = List::of;

  /** What the relay gets in place of each envelope from the player. */
  volatile Function<GameRelayEnvelope, List<GameRelayEnvelope>> toRelay = List::of;

  private final URI relayUri;
  private final StandaloneWebsocketServer server;
  private volatile GenericWebSocketClient relay;

  TamperingProxy(final URI relayUri) throws IOException {
    this.relayUri = relayUri;
    final WebSocketMessagingBus messagingBus = new WebSocketMessagingBus();
    messagingBus.addMessageListener(
        GameRelayEnvelope.TYPE,
        context -> {
          if (relay == null) {
            relay = connectToRelay(context.getSenderSession());
          }
          toRelay.apply(context.getMessage()).forEach(relay::sendMessage);
        });
    messagingBus.addSessionDisconnectListener((bus, session) -> relay.shutdown());
    server =
        new StandaloneWebsocketServer(
            new GenericWebSocket(messagingBus),
            new InetSocketAddress(InetAddress.getLoopbackAddress(), 0),
            new ConnectionLimits(10, 10, 10, 10, 20 * 1024 * 1024, Duration.ofMinutes(1)),
            Set.of());
    server.startAndAwaitBind();
  }

  private GenericWebSocketClient connectToRelay(final WebSocketSession player) {
    final GenericWebSocketClient client = new GenericWebSocketClient(relayUri, Map.of());
    client.addListener(
        GameRelayEnvelope.TYPE,
        envelope ->
            toPlayer
                .apply(envelope)
                .forEach(changed -> player.sendText(new Gson().toJson(changed.toEnvelope()))));
    client.connect();
    return client;
  }

  URI getUri() {
    return GameRelayServer.createLocalhostConnectionUri(server.getPort());
  }

  @Override
  public void close() {
    server.shutdown();
  }
}
