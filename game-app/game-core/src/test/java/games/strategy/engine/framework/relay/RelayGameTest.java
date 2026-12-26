package games.strategy.engine.framework.relay;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.net.websocket.transport.FakeLobby;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class RelayGameTest {
  private static final URI RELAY = URI.create("ws://relay.example.org/relay");
  private static final URI LOBBY = URI.create("https://lobby.example.org");

  private final InputStream originalInput = System.in;

  @AfterEach
  void restoreSystem() {
    System.setIn(originalInput);
    System.clearProperty("triplea.relay.game");
  }

  private static void startAsProcessOfLobbyWindow(final RelayGame relayGame) {
    System.setProperty("triplea.relay.game", "true");
    System.setIn(new ByteArrayInputStream(relayGame.toJson().getBytes(StandardCharsets.UTF_8)));
  }

  @Test
  @DisplayName("The game process gets all that the lobby window hands over")
  void handOver() {
    final RelayGame sent = new FakeLobby().relayGameToHost(RELAY, LOBBY, "game", "ann");
    startAsProcessOfLobbyWindow(sent);

    final RelayGame received = RelayGame.readFromLobbyWindow().orElseThrow();

    assertThat(received).isEqualTo(sent);
    assertThat(received.listing()).isEqualTo(new RelayGame.Listing(LOBBY, "host-api-key"));
    assertThat(received.credentials().getPass().playerName()).isEqualTo("ann");
    assertThat(received.credentials().getPlayerKeys().getPrivate()).isNotNull();
  }

  @Test
  @DisplayName("A process that nobody hands a game does not wait for one on its standard input")
  void notStartedByLobbyWindow() {
    assertThat(RelayGame.readFromLobbyWindow()).isEmpty();
  }

  @Test
  @DisplayName("What a log could contain of the game has no secrets in it")
  void toStringWithoutSecrets() {
    final RelayGame relayGame = new FakeLobby().relayGameToHost(RELAY, LOBBY, "game", "ann");

    assertThat(relayGame + " " + relayGame.listing())
        .isEqualTo(
            "RelayGame[relayUri=ws://relay.example.org/relay]"
                + " Listing[lobbyUri=https://lobby.example.org]");
  }
}
