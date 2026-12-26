package org.triplea.game.server;

import java.io.IOException;
import lombok.extern.slf4j.Slf4j;
import org.triplea.http.client.lobby.game.relay.RelayKeepAlive;

/**
 * Runs a relay as its own process, with {@link RelayServerSettings} from the environment. The
 * process ends if the relay does, so that whatever runs it can start it again.
 */
@Slf4j
public final class RelayServerMain {
  private RelayServerMain() {}

  public static void main(final String[] args) throws InterruptedException, IOException {
    final RelayServerSettings settings = RelayServerSettings.read(System.getenv());
    final GameRelayServer relayServer = createRelay(settings);
    Runtime.getRuntime().addShutdownHook(new Thread(relayServer::stop));
    relayServer.start();
    settings.lobby().ifPresent(lobby -> createLobbyLink(relayServer, lobby).start());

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
                .build(),
        relayServer::banFromAllGames);
  }
}
