package org.triplea.game.server;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.triplea.http.client.lobby.game.relay.RelayKeepAlive;
import org.triplea.java.Interruptibles;
import sun.misc.Signal;
import sun.misc.SignalHandler;

/**
 * Runs a relay as its own process, with {@link RelayServerSettings} from the environment. The
 * process ends if the relay does, so that whatever runs it can start it again.
 *
 * <p>The first SIGTERM or SIGINT makes the relay take no new games and stop when its last game is
 * over; a second one stops it at once.
 */
@Slf4j
public final class RelayServerMain {
  private RelayServerMain() {}

  public static void main(final String[] args) throws InterruptedException, IOException {
    final RelayServerSettings settings = RelayServerSettings.read(System.getenv());
    final GameRelayServer relayServer = createRelay(settings);
    Runtime.getRuntime().addShutdownHook(new Thread(relayServer::stop));
    relayServer.start();
    final Optional<LobbyLink> lobbyLink =
        settings.lobby().map(lobby -> createLobbyLink(relayServer, lobby));
    lobbyLink.ifPresent(LobbyLink::start);
    // Java's own handling runs the shutdown hooks at the first signal, and ignores a second one.
    // It calls the handler on a new thread each time.
    final SignalHandler handler =
        signal -> {
          if (!relayServer.isDraining()) {
            relayServer.startDraining();
            lobbyLink.ifPresent(LobbyLink::sendKeepAliveNow);
            awaitEndOfGames(relayServer, settings.drainLimit());
          }
          log.info("Stopping with {} games left", relayServer.gameCount());
          System.exit(0);
        };
    Signal.handle(new Signal("TERM"), handler);
    Signal.handle(new Signal("INT"), handler);

    relayServer.awaitEnd();
    // Waits forever if the process is stopping already, which then ends with its own exit code.
    System.exit(1);
  }

  private static GameRelayServer createRelay(final RelayServerSettings settings) {
    return settings
        .passVerifier()
        .map(
            passVerifier ->
                new GameRelayServer(
                    settings.bindAddress(), passVerifier, settings.trustedProxies()))
        .orElseGet(
            () -> {
              log.warn(
                  "{} is not set: anyone can join and host games on this relay",
                  RelayServerSettings.LOBBY_KEYS);
              return new GameRelayServer(settings.bindAddress());
            });
  }

  private static LobbyLink createLobbyLink(
      final GameRelayServer relayServer, final RelayServerSettings.Lobby lobby) {
    return new LobbyLink(
        lobby.lobbyUri(),
        lobby.secret(),
        () ->
            RelayKeepAlive.builder()
                .relayUri(lobby.publicUri())
                .gameCount(relayServer.gameCount())
                .capacity(lobby.capacity())
                .draining(relayServer.isDraining())
                .build(),
        relayServer::banFromAllGames);
  }

  private static void awaitEndOfGames(final GameRelayServer relayServer, final Duration limit) {
    log.info(
        "Taking no new games; {} are left. Stopping when they are over, after {} minutes, or at a"
            + " second signal.",
        relayServer.gameCount(),
        limit.toMinutes());
    final Instant deadline = Instant.now().plus(limit);
    do {
      // The first time, this also leaves the lobby time to hear of it.
      Interruptibles.sleep(2000);
    } while (relayServer.gameCount() > 0 && Instant.now().isBefore(deadline));
  }
}
