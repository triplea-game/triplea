package games.strategy.engine.framework.relay;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.net.URI;
import java.security.KeyPair;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.triplea.domain.data.ApiKey;
import org.triplea.http.client.lobby.HttpLobbyClient;
import org.triplea.http.client.lobby.game.relay.Ed25519;
import org.triplea.http.client.lobby.game.relay.PlayerKeyProof;
import org.triplea.http.client.lobby.game.relay.RelayGameJoinResponse;
import org.triplea.http.client.lobby.game.relay.RelayGameReservationResponse;

class RelayPassRequesterTest {
  private final WireMockServer lobby = new WireMockServer(0);
  private final KeyPair playerKeys = Ed25519.generateKeyPair();
  private RelayPassRequester requester;

  @BeforeEach
  void startLobby() {
    lobby.start();
    final URI lobbyUri = URI.create(lobby.baseUrl());
    requester =
        new RelayPassRequester(
            HttpLobbyClient.newClient(lobbyUri, ApiKey.of("login")), () -> playerKeys);
  }

  @AfterEach
  void stopLobby() {
    lobby.stop();
  }

  @Test
  @DisplayName("The host reserves a game with the player's key and login, and can then list it")
  void reserve() {
    lobby.stubFor(
        post(urlEqualTo("/lobby/relay-games/reserve"))
            .willReturn(
                aResponse()
                    .withBody(
"""
{"result":"RESERVED","gameId":"id","relayUri":"ws://relay","hostPass":"pass",
"hostApiKey":"host-key","lobbyPublicKeys":["lobby-key"]}
""")));

    final RelayPassRequester.Answer<RelayGameReservationResponse.Result> reservation =
        requester.reserveGame("secret");

    assertThat(reservation.result()).isEqualTo(RelayGameReservationResponse.Result.RESERVED);
    assertThat(reservation.game().signedPass()).isEqualTo("pass");
    assertThat(reservation.game().playerKeys()).isEqualTo(PlayerKeys.of(playerKeys));
    assertThat(reservation.game().listing())
        .isEqualTo(new RelayGame.Listing(URI.create(lobby.baseUrl()), "host-key"));
    lobby.verify(
        postRequestedFor(urlEqualTo("/lobby/relay-games/reserve"))
            .withHeader("Authorization", equalTo("Bearer login"))
            .withRequestBody(matchingJsonPath("$.password", equalTo("secret")))
            .withRequestBody(
                matchingJsonPath(
                    "$.playerPublicKey", equalTo(Ed25519.toText(playerKeys.getPublic()))))
            .withRequestBody(matchingJsonPath("$.playerKeyProof", equalTo(proofForLogin()))));
  }

  /** Ed25519 signatures of the same text are the same. */
  private String proofForLogin() {
    return PlayerKeyProof.sign(playerKeys.getPrivate(), "login");
  }

  @Test
  @DisplayName("A player who joins proves with the login to own the key that goes into the pass")
  void join() {
    lobby.stubFor(
        post(urlEqualTo("/lobby/relay-games/join"))
            .willReturn(
                aResponse()
                    .withBody(
"""
{"result":"ADMITTED","relayUri":"ws://relay","playerPass":"pass","lobbyPublicKeys":["lobby-key"]}
""")));

    final RelayPassRequester.Answer<RelayGameJoinResponse.Result> admission =
        requester.joinGame("id", "secret");

    assertThat(admission.game().signedPass()).isEqualTo("pass");
    assertThat(admission.game().playerKeys()).isEqualTo(PlayerKeys.of(playerKeys));
    lobby.verify(
        postRequestedFor(urlEqualTo("/lobby/relay-games/join"))
            .withHeader("Authorization", equalTo("Bearer login"))
            .withRequestBody(matchingJsonPath("$.gameId", equalTo("id")))
            .withRequestBody(matchingJsonPath("$.password", equalTo("secret")))
            .withRequestBody(
                matchingJsonPath(
                    "$.playerPublicKey", equalTo(Ed25519.toText(playerKeys.getPublic()))))
            .withRequestBody(matchingJsonPath("$.playerKeyProof", equalTo(proofForLogin()))));
  }

  @Test
  @DisplayName("A lobby that knows nothing of relay servers has none available")
  void olderLobby() {
    assertThat(requester.reserveGame(null).result())
        .isEqualTo(RelayGameReservationResponse.Result.NO_RELAY_AVAILABLE);
  }

  @Test
  @DisplayName("A player whom the lobby does not admit gets the reason and no game")
  void refusedToJoin() {
    lobby.stubFor(
        post(urlEqualTo("/lobby/relay-games/join"))
            .withRequestBody(matchingJsonPath("$.gameId", equalTo("id")))
            .willReturn(aResponse().withBody("{\"result\":\"WRONG_PASSWORD\"}")));

    assertThat(requester.joinGame("id", "guess"))
        .isEqualTo(
            new RelayPassRequester.Answer<>(RelayGameJoinResponse.Result.WRONG_PASSWORD, null));
  }
}
