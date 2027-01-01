package games.strategy.net.websocket.transport;

import java.security.KeyPair;
import lombok.Getter;
import org.triplea.http.client.lobby.game.relay.Ed25519;
import org.triplea.http.client.lobby.game.relay.JoinPass;
import org.triplea.http.client.lobby.game.relay.JoinPassVerifier;

/** What a player needs for a game on a relay server that admits only players the lobby sent. */
@Getter
public final class RelayCredentials {
  /** The player's pass as text, as the lobby signed it. */
  private final String signedPass;

  private final JoinPass pass;
  private final KeyPair playerKeys;

  /** Knows the lobby's public keys, to check the passes of the other members. */
  private final JoinPassVerifier passVerifier;

  /**
   * @throws IllegalArgumentException If the lobby did not sign the pass, or if it is for a player
   *     with other keys.
   */
  public RelayCredentials(
      final String signedPass, final KeyPair playerKeys, final JoinPassVerifier passVerifier) {
    this.signedPass = signedPass;
    this.playerKeys = playerKeys;
    this.passVerifier = passVerifier;
    pass =
        passVerifier
            .verify(signedPass)
            .orElseThrow(() -> new IllegalArgumentException("The lobby did not sign this pass"));
    if (!pass.playerPublicKey().equals(Ed25519.toText(playerKeys.getPublic()))) {
      throw new IllegalArgumentException("This pass belongs to a player with other keys");
    }
  }
}
