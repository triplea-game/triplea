package games.strategy.engine.framework.relay;

import feign.FeignException;
import java.security.KeyPair;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import lombok.AllArgsConstructor;
import org.triplea.http.client.lobby.HttpLobbyClient;
import org.triplea.http.client.lobby.game.relay.Ed25519;
import org.triplea.http.client.lobby.game.relay.PlayerKeyProof;
import org.triplea.http.client.lobby.game.relay.RelayGameJoinRequest;
import org.triplea.http.client.lobby.game.relay.RelayGameJoinResponse;
import org.triplea.http.client.lobby.game.relay.RelayGameReservationRequest;
import org.triplea.http.client.lobby.game.relay.RelayGameReservationResponse;

/**
 * Asks the lobby for the pass that a player needs to host or join a game on a relay server, and
 * proves to it that the player owns the key that goes into the pass. Nothing else does.
 */
@AllArgsConstructor
public class RelayPassRequester {
  private final HttpLobbyClient lobby;
  private final Supplier<KeyPair> playerKeys;

  /**
   * @param result One of those in the lobby's response.
   * @param game Null unless the player can host or join.
   */
  public record Answer<R>(R result, @Nullable RelayGame game) {}

  /**
   * @param password What others need to join the game; null for none.
   * @throws FeignException If the lobby can't be reached, or refuses to answer.
   */
  public Answer<RelayGameReservationResponse.Result> reserveGame(@Nullable final String password) {
    final KeyPair keys = playerKeys.get();
    final RelayGameReservationResponse response;
    try {
      response =
          lobby
              .getRelayGameClient()
              .reserveGame(
                  RelayGameReservationRequest.builder()
                      .playerPublicKey(Ed25519.toText(keys.getPublic()))
                      .playerKeyProof(proofOf(keys))
                      .password(password)
                      .build());
    } catch (final FeignException.NotFound e) {
      // A lobby from before relay servers
      return new Answer<>(RelayGameReservationResponse.Result.NO_RELAY_AVAILABLE, null);
    }
    return new Answer<>(
        response.result(),
        response.result() == RelayGameReservationResponse.Result.RESERVED
            ? RelayGame.toHost(response, keys, lobby.getLobbyUri())
            : null);
  }

  /**
   * @param password Null or empty if the game has none.
   * @throws FeignException If the lobby can't be reached, or refuses to answer.
   */
  public Answer<RelayGameJoinResponse.Result> joinGame(
      final String gameId, @Nullable final String password) {
    final KeyPair keys = playerKeys.get();
    final RelayGameJoinResponse response =
        lobby
            .getRelayGameClient()
            .joinGame(
                RelayGameJoinRequest.builder()
                    .gameId(gameId)
                    .playerPublicKey(Ed25519.toText(keys.getPublic()))
                    .playerKeyProof(proofOf(keys))
                    .password(password)
                    .build());
    return new Answer<>(
        response.result(),
        response.result() == RelayGameJoinResponse.Result.ADMITTED
            ? RelayGame.toJoin(response, keys)
            : null);
  }

  private String proofOf(final KeyPair keys) {
    return PlayerKeyProof.sign(keys.getPrivate(), lobby.getApiKey().getValue());
  }
}
