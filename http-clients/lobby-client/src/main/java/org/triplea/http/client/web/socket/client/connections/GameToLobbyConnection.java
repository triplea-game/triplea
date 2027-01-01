package org.triplea.http.client.web.socket.client.connections;

import java.net.InetAddress;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.triplea.domain.data.ApiKey;
import org.triplea.domain.data.SystemIdLoader;
import org.triplea.domain.data.UserName;
import org.triplea.http.client.ClientIdentifiers;
import org.triplea.http.client.HttpClientConstants;
import org.triplea.http.client.lobby.HttpLobbyClient;
import org.triplea.http.client.lobby.game.hosting.request.GameHostingResponse;
import org.triplea.http.client.lobby.game.lobby.watcher.GamePostingRequest;
import org.triplea.http.client.lobby.game.lobby.watcher.GamePostingResponse;
import org.triplea.http.client.lobby.game.lobby.watcher.LobbyGame;
import org.triplea.http.client.lobby.game.lobby.watcher.LobbyWatcherClient;
import org.triplea.http.client.lobby.game.relay.RelayGamePostingRequest;
import org.triplea.http.client.web.socket.GenericWebSocketClient;
import org.triplea.http.client.web.socket.WebSocket;
import org.triplea.http.client.web.socket.WebsocketPaths;
import org.triplea.http.client.web.socket.messages.MessageType;
import org.triplea.http.client.web.socket.messages.WebSocketMessage;
import org.triplea.java.IpAddressParser;
import org.triplea.java.concurrency.AsyncRunner;

/**
 * Represents a connection from a hosted game to lobby. A hosted game can perform actions like send
 * a game update so that the lobby updates the game listing. A hosted game will receive messages
 * from lobby for example like a player banned notification.
 */
@Slf4j
public class GameToLobbyConnection {

  private final HttpLobbyClient lobbyClient;
  private final LobbyWatcherClient lobbyWatcherClient;
  private final WebSocket webSocket;
  @Getter private final InetAddress publicVisibleIp;

  /** A single thread, so that an older game update never overwrites a newer one. */
  private final Executor gameUpdateExecutor =
      Executors.newSingleThreadExecutor(Thread.ofVirtual().name("lobby-game-updates").factory());

  /** Set only for a game on a relay server, which has its ID before it is posted. */
  @Nullable private final String relayGameId;

  public GameToLobbyConnection(
      final URI lobbyUri,
      final GameHostingResponse gameHostingResponse,
      final Consumer<String> errorHandler) {
    this(
        lobbyUri,
        ApiKey.of(gameHostingResponse.getApiKey()),
        IpAddressParser.fromString(gameHostingResponse.getPublicVisibleIp()),
        null,
        errorHandler);
  }

  private GameToLobbyConnection(
      final URI lobbyUri,
      final ApiKey apiKey,
      final InetAddress publicVisibleIp,
      @Nullable final String relayGameId,
      final Consumer<String> errorHandler) {
    this.publicVisibleIp = publicVisibleIp;
    this.relayGameId = relayGameId;
    lobbyClient = HttpLobbyClient.newClient(lobbyUri, apiKey);

    webSocket =
        GenericWebSocketClient.builder()
            .errorHandler(errorHandler)
            .websocketUri(URI.create(lobbyUri.toString() + WebsocketPaths.GAME_CONNECTIONS))
            .headers(
                Map.of(
                    ClientIdentifiers.VERSION_HEADER,
                    HttpClientConstants.CLIENT_VERSION,
                    ClientIdentifiers.SYSTEM_ID_HEADER,
                    SystemIdLoader.load().getValue()))
            .build();
    webSocket.connect();
    lobbyWatcherClient =
        LobbyWatcherClient.newClient(lobbyClient.getLobbyUri(), lobbyClient.getApiKey());
  }

  /**
   * Creates the connection of a game that was reserved on a relay server. The lobby lists the
   * relay's address with it, so this computer's address is neither known here nor sent.
   *
   * @param hostApiKey The key that came with the reservation.
   */
  public static GameToLobbyConnection forRelayGame(
      final URI lobbyUri,
      final ApiKey hostApiKey,
      final String gameId,
      final Consumer<String> errorHandler) {
    return new GameToLobbyConnection(
        lobbyUri, hostApiKey, InetAddress.getLoopbackAddress(), gameId, errorHandler);
  }

  public <T extends WebSocketMessage> void addMessageListener(
      final MessageType<T> messageType, final Consumer<T> messageHandler) {
    webSocket.addListener(messageType, messageHandler);
  }

  /**
   * Lists the game in the lobby. The lobby refuses if it can't connect to the game or, on a relay
   * server, if it does not know the reservation anymore.
   */
  public GamePostingResponse postGame(final GamePostingRequest gamePostingRequest) {
    if (relayGameId == null) {
      return lobbyWatcherClient.postGame(gamePostingRequest);
    }
    return GamePostingResponse.builder()
        .gameId(relayGameId)
        .connectivityCheckSucceeded(
            lobbyClient
                .getRelayGameClient()
                .postGame(
                    RelayGamePostingRequest.builder()
                        .gameId(relayGameId)
                        .lobbyGame(gamePostingRequest.getLobbyGame())
                        .playerNames(gamePostingRequest.getPlayerNames())
                        .build()))
        .build();
  }

  public boolean sendKeepAlive(final String gameId) {
    return lobbyWatcherClient.sendKeepAlive(gameId);
  }

  /** Returns at once: the game goes on, also if the lobby refuses the update or is down. */
  public void updateGame(final String gameId, final LobbyGame lobbyGame) {
    AsyncRunner.runAsync(() -> lobbyWatcherClient.updateGame(gameId, lobbyGame), gameUpdateExecutor)
        .exceptionally(e -> log.info("Failed to update the game in the lobby", e));
  }

  public void disconnect(final String gameId) {
    AsyncRunner.runAsync(() -> lobbyWatcherClient.removeGame(gameId))
        .exceptionally(e -> log.info("Could not complete lobby game remove call", e));
  }

  public boolean isPlayerBanned(final String ip) {
    return lobbyClient
        .getRemoteActionsClient()
        .checkIfPlayerIsBanned(IpAddressParser.fromString(ip));
  }

  public void close() {
    webSocket.close();
  }

  public void playerJoined(final String gameId, final UserName playerName) {
    AsyncRunner.runAsync(() -> lobbyWatcherClient.playerJoined(gameId, playerName))
        .exceptionally(e -> log.info("Failed to notify lobby a player connected", e));
  }

  public void playerLeft(final String gameId, final UserName playerName) {
    AsyncRunner.runAsync(() -> lobbyWatcherClient.playerLeft(gameId, playerName))
        .exceptionally(e -> log.info("Failed to notify lobby a player left", e));
  }
}
