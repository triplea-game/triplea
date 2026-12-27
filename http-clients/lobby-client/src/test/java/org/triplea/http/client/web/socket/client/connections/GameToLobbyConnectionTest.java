package org.triplea.http.client.web.socket.client.connections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.triplea.http.client.ServerPaths;
import org.triplea.http.client.lobby.game.hosting.request.GameHostingResponse;
import org.triplea.http.client.lobby.game.lobby.watcher.LobbyGame;
import org.triplea.java.Interruptibles;

class GameToLobbyConnectionTest {

  @Test
  void updateGameNeitherWaitsForTheLobbyNorFailsWhenItRefuses() throws Exception {
    final CountDownLatch lobbyAnswers = new CountDownLatch(1);
    final BlockingQueue<String> updates = new LinkedBlockingQueue<>();
    final HttpServer lobby =
        HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    lobby.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    lobby.createContext(
        "/" + ServerPaths.UPDATE_GAME_PATH,
        exchange -> {
          final byte[] body = exchange.getRequestBody().readAllBytes();
          Interruptibles.await(lobbyAnswers);
          updates.add(new String(body, StandardCharsets.UTF_8));
          exchange.sendResponseHeaders(403, -1);
          exchange.close();
        });
    lobby.start();
    try {
      final GameToLobbyConnection connection =
          new GameToLobbyConnection(
              URI.create("http://127.0.0.1:" + lobby.getAddress().getPort()),
              GameHostingResponse.builder().publicVisibleIp("127.0.0.1").apiKey("key").build(),
              error -> {});

      assertTimeoutPreemptively(
          Duration.ofSeconds(5),
          () -> {
            connection.updateGame("game-id", LobbyGame.builder().comments("first").build());
            connection.updateGame("game-id", LobbyGame.builder().comments("second").build());
          });

      lobbyAnswers.countDown();
      assertThat(updates.poll(5, TimeUnit.SECONDS)).contains("first");
      assertThat(updates.poll(5, TimeUnit.SECONDS)).contains("second");
      connection.close();
    } finally {
      lobby.stop(0);
    }
  }
}
