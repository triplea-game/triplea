package games.strategy.net.websocket.transport;

import games.strategy.engine.framework.relay.RelayGame;
import java.net.URI;
import java.security.KeyPair;
import java.util.List;
import org.triplea.http.client.lobby.game.relay.Ed25519;
import org.triplea.http.client.lobby.game.relay.JoinPass;
import org.triplea.http.client.lobby.game.relay.JoinPassSigner;
import org.triplea.http.client.lobby.game.relay.JoinPassVerifier;
import org.triplea.http.client.lobby.game.relay.RelayGameJoinResponse;
import org.triplea.http.client.lobby.game.relay.RelayGameReservationResponse;

/** Signs passes with keys of its own, as the lobby does. */
public final class FakeLobby {
  private final KeyPair keys = Ed25519.generateKeyPair();
  public final JoinPassVerifier passVerifier = new JoinPassVerifier(List.of(keys.getPublic()));

  public RelayCredentials hostPass(final String gameId, final String playerName) {
    return credentials(gameId, playerName, true, Ed25519.generateKeyPair(), Long.MAX_VALUE);
  }

  public RelayCredentials guestPass(final String gameId, final String playerName) {
    return guestPass(gameId, playerName, Ed25519.generateKeyPair());
  }

  RelayCredentials guestPass(
      final String gameId, final String playerName, final KeyPair playerKeys) {
    return credentials(gameId, playerName, false, playerKeys, Long.MAX_VALUE);
  }

  /** What a host has some minutes after joining. */
  RelayCredentials expiredHostPass(final String gameId, final String playerName) {
    return credentials(gameId, playerName, true, Ed25519.generateKeyPair(), 1);
  }

  /** What the lobby window hands to the process of the game's host. */
  public RelayGame relayGameToHost(
      final URI relayUri, final URI lobbyUri, final String gameId, final String playerName) {
    final RelayCredentials host = hostPass(gameId, playerName);
    return RelayGame.toHost(
        RelayGameReservationResponse.builder()
            .result(RelayGameReservationResponse.Result.RESERVED)
            .gameId(gameId)
            .relayUri(relayUri.toString())
            .hostPass(host.getSignedPass())
            .hostApiKey("host-api-key")
            .lobbyPublicKeys(List.of(Ed25519.toText(keys.getPublic())))
            .build(),
        host.getPlayerKeys(),
        lobbyUri);
  }

  /** What the lobby window hands to the process of a player who joins. */
  public RelayGame relayGameToJoin(
      final URI relayUri, final String gameId, final String playerName) {
    final RelayCredentials guest = guestPass(gameId, playerName);
    return RelayGame.toJoin(
        RelayGameJoinResponse.builder()
            .result(RelayGameJoinResponse.Result.ADMITTED)
            .relayUri(relayUri.toString())
            .playerPass(guest.getSignedPass())
            .lobbyPublicKeys(List.of(Ed25519.toText(keys.getPublic())))
            .build(),
        guest.getPlayerKeys());
  }

  private RelayCredentials credentials(
      final String gameId,
      final String playerName,
      final boolean host,
      final KeyPair playerKeys,
      final long expiresAtEpochSecond) {
    final JoinPass pass =
        JoinPass.builder()
            .gameId(gameId)
            .playerName(playerName)
            .host(host)
            .playerPublicKey(Ed25519.toText(playerKeys.getPublic()))
            .issuedAtEpochSecond(0)
            .expiresAtEpochSecond(expiresAtEpochSecond)
            .build();
    final String signedPass = new JoinPassSigner(keys.getPrivate(), keys.getPublic()).sign(pass);
    return new RelayCredentials(signedPass, playerKeys, passVerifier);
  }
}
