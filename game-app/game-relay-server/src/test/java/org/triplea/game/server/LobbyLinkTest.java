package org.triplea.game.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.triplea.http.client.lobby.game.relay.RelayKeepAlive;

/** A relay's dealings with the lobby, over real connections. */
class LobbyLinkTest {
  private static final RelayKeepAlive IDLE =
      new RelayKeepAlive("wss://relay.example.org/relay", 0, 50, false);

  private LobbyLink link;

  private void startLink(final int lobbyPort, final Duration keepAliveInterval) {
    link =
        new LobbyLink(
            URI.create("http://localhost:" + lobbyPort),
            "the secret",
            () -> IDLE,
            keepAliveInterval);
    link.start();
  }

  @AfterEach
  void stopLink() {
    link.stop();
  }

  @Test
  @DisplayName("The relay registers and keeps itself registered, with the headers the lobby needs")
  void keepAlives() throws Exception {
    try (FakeLobby lobby = new FakeLobby(0, "the secret")) {
      startLink(lobby.port(), Duration.ofMillis(200));

      await().until(() -> lobby.acceptedKeepAlives.size() >= 3);

      final FakeLobby.Request keepAlive = lobby.acceptedKeepAlives.getFirst();
      assertThat(keepAlive.keepAlive()).isEqualTo(IDLE);
      assertThat(keepAlive.headers()).containsEntry("Triplea-Version", "2.7");
      assertThat(keepAlive.headers().get("System-Id-Header")).isNotBlank();
    }
  }

  @Test
  @DisplayName("After a lobby restart, the relay registers again")
  void lobbyRestart() throws Exception {
    final int port;
    try (FakeLobby lobby = new FakeLobby(0, "the secret")) {
      port = lobby.port();
      startLink(port, Duration.ofMillis(200));
      await().until(() -> !lobby.acceptedKeepAlives.isEmpty());
    }

    try (FakeLobby restarted = new FakeLobby(port, "the secret")) {
      await().until(() -> !restarted.acceptedKeepAlives.isEmpty());
    }
  }

  @Test
  @DisplayName("A relay that starts before the lobby waits for it, and logs that once")
  void lobbyIsDownAtFirst() throws Exception {
    final Logger logger = (Logger) LoggerFactory.getLogger(LobbyLink.class);
    final ListAppender<ILoggingEvent> logged = new ListAppender<>();
    logged.start();
    logger.addAppender(logged);
    logger.setLevel(Level.INFO);
    try {
      final int port = FakeLobby.findFreePort();
      startLink(port, Duration.ofMillis(50));
      Thread.sleep(3000);
      assertThat(logged.list)
          .singleElement()
          .satisfies(event -> assertThat(event.getMessage()).startsWith("Not registered"));

      try (FakeLobby lobby = new FakeLobby(port, "the secret")) {
        await().until(() -> !lobby.acceptedKeepAlives.isEmpty());
      }
    } finally {
      logger.detachAppender(logged);
      logger.setLevel(null);
    }
  }

  @Test
  @DisplayName("A refused relay asks less often, and registers once its secret is right")
  void refusedSecret() throws Exception {
    try (FakeLobby lobby = new FakeLobby(0, "another secret")) {
      startLink(lobby.port(), Duration.ofMillis(200));
      Thread.sleep(2000);
      assertThat(lobby.refusedKeepAlives).hasSize(1);

      lobby.secret = "the secret";

      await().until(() -> !lobby.acceptedKeepAlives.isEmpty());
    }
  }
}
