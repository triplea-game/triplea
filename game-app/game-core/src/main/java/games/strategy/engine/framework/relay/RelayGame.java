package games.strategy.engine.framework.relay;

import com.google.common.base.Preconditions;
import com.google.gson.Gson;
import games.strategy.engine.framework.CliProperties;
import games.strategy.net.websocket.transport.RelayCredentials;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;
import org.triplea.http.client.lobby.game.relay.Ed25519;
import org.triplea.http.client.lobby.game.relay.JoinPassVerifier;
import org.triplea.http.client.lobby.game.relay.RelayGameJoinResponse;
import org.triplea.http.client.lobby.game.relay.RelayGameReservationResponse;

/**
 * What the process of a game needs to host or join that game on a relay server. The lobby window
 * gets it from the lobby, and hands it over on the standard input of the process that it starts:
 * other users of the computer can read a command line, and a file could be left behind.
 *
 * @param listing Null for a player who joins.
 */
public record RelayGame(
    URI relayUri,
    String signedPass,
    PlayerKeys playerKeys,
    List<String> lobbyPublicKeys,
    @Nullable Listing listing) {

  private static final Gson GSON = new Gson();

  /**
   * How the host lists the game in the lobby.
   *
   * @param hostApiKey Allows no more than that; the player's login stays in the lobby window.
   */
  public record Listing(URI lobbyUri, String hostApiKey) {
    @Override
    public String toString() {
      return "Listing[lobbyUri=" + lobbyUri + "]";
    }
  }

  /**
   * @param response One with the result {@code RESERVED}.
   */
  public static RelayGame toHost(
      final RelayGameReservationResponse response, final KeyPair playerKeys, final URI lobbyUri) {
    return new RelayGame(
        URI.create(response.relayUri()),
        response.hostPass(),
        PlayerKeys.of(playerKeys),
        response.lobbyPublicKeys(),
        new Listing(lobbyUri, response.hostApiKey()));
  }

  /**
   * @param response One with the result {@code ADMITTED}.
   */
  public static RelayGame toJoin(final RelayGameJoinResponse response, final KeyPair playerKeys) {
    return new RelayGame(
        URI.create(response.relayUri()),
        response.playerPass(),
        PlayerKeys.of(playerKeys),
        response.lobbyPublicKeys(),
        null);
  }

  /** For the standard input of a process started with {@link CliProperties#TRIPLEA_RELAY_GAME}. */
  public String toJson() {
    return GSON.toJson(this);
  }

  /** Returns what the lobby window handed to this process, if it did. Can be called only once. */
  public static Optional<RelayGame> readFromLobbyWindow() {
    return Boolean.getBoolean(CliProperties.TRIPLEA_RELAY_GAME)
        ? Optional.of(read(System.in))
        : Optional.empty();
  }

  private static RelayGame read(final InputStream input) {
    try {
      final String json = new String(input.readAllBytes(), StandardCharsets.UTF_8);
      return Preconditions.checkNotNull(
          GSON.fromJson(json, RelayGame.class), "Nothing on the standard input");
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /**
   * @throws IllegalArgumentException If the lobby gave out a pass that is of no use.
   */
  public RelayCredentials credentials() {
    return new RelayCredentials(
        signedPass,
        playerKeys.toKeyPair(),
        new JoinPassVerifier(lobbyPublicKeys.stream().map(Ed25519::parsePublicKey).toList()));
  }

  /** Leaves out the keys, so that they can't end up in a log. */
  @Override
  public String toString() {
    return "RelayGame[relayUri=" + relayUri + "]";
  }
}
