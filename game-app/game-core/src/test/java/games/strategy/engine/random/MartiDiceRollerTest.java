package games.strategy.engine.random;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.github.tomakehurst.wiremock.WireMockServer;
import games.strategy.engine.random.IRemoteDiceServer.DiceServerException;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import java.net.URI;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

public class MartiDiceRollerTest extends AbstractClientSettingTestCase {
  private static final String threeDiceSuccess =
      """
      {"status":"OK","result":{"dice":[22,5,100],"signature":"sig","date":123}}
      """;

  private static final String singleDieSuccess =
      """
      {"status":"OK","result":{"dice":[1337]}}
      """;

  private static final String singleError =
      """
      {"status":"Error","errors":["Error description."]}
      """;

  private static final String multipleErrors =
      """
      {"status":"Error","errors":["first","second"]}
      """;

  private static final String zeroDie =
      """
      {"status":"OK","result":{"dice":[0]}}
      """;

  private static final String zeroDieInList =
      """
      {"status":"OK","result":{"dice":[1,0,12]}}
      """;

  private final MartiDiceRoller martiDiceRoller =
      MartiDiceRoller.builder()
          .diceRollerUri(URI.create("http://uri.invalid"))
          .ccAddress("")
          .toAddress("")
          .build();

  @Test
  @SuppressWarnings("unchecked")
  void singleDie() throws Exception {
    final Integer[] dice = boxedArray(martiDiceRoller.getDice(singleDieSuccess, 0));

    assertThat(dice).containsExactly(1336);
  }

  @Test
  @SuppressWarnings("unchecked")
  void successfulMessageGetsExtractedCorrectly() throws Exception {
    final Integer[] dice = boxedArray(martiDiceRoller.getDice(threeDiceSuccess, 0));

    assertThat(dice).containsExactly(21, 4, 99);
  }

  @Test
  void unsuccessfulMessageGetsExtractedCorrectly() {
    final Exception exception =
        assertThrows(DiceServerException.class, () -> martiDiceRoller.getDice(singleError, 0));
    assertThat(exception.getMessage()).isEqualTo("Error description.");
  }

  @Test
  void multipleErrorsAreJoined() {
    final Exception exception =
        assertThrows(DiceServerException.class, () -> martiDiceRoller.getDice(multipleErrors, 0));
    assertThat(exception.getMessage()).isEqualTo("first; second");
  }

  @Test
  void invalidFormatThrows() {
    assertThrows(IllegalStateException.class, () -> martiDiceRoller.getDice("", 0));
    assertThrows(IllegalStateException.class, () -> martiDiceRoller.getDice("not json", 0));
    assertThrows(IllegalStateException.class, () -> martiDiceRoller.getDice("{}", 0));
    assertThrows(IllegalStateException.class, () -> martiDiceRoller.getDice(zeroDie, 0));
    assertThrows(IllegalStateException.class, () -> martiDiceRoller.getDice(zeroDieInList, 0));
  }

  @Test
  void postRequestTellsTheServerWhatTheRollIsFor() throws Exception {
    final WireMockServer server = new WireMockServer(0);
    try {
      server.start();
      server.stubFor(post(urlEqualTo("/api/roll")).willReturn(okJson(singleDieSuccess)));
      final MartiDiceRoller roller =
          MartiDiceRoller.builder()
              .diceRollerUri(URI.create("http://localhost:" + server.port()))
              .toAddress("a@example.com")
              .ccAddress("b@example.com")
              .build();

      final String response =
          roller.postRequest(6, 2, "Germans roll dice for 2 armour in Ukraine, round 1");

      assertThat(response).isEqualTo(singleDieSuccess);
      server.verify(
          postRequestedFor(urlEqualTo("/api/roll"))
              .withFormParam("times", equalTo("2"))
              .withFormParam("max", equalTo("6"))
              .withFormParam("email1", equalTo("a@example.com"))
              .withFormParam("email2", equalTo("b@example.com"))
              .withFormParam(
                  "description", equalTo("Germans roll dice for 2 armour in Ukraine, round 1")));
    } finally {
      server.stop();
    }
  }

  private static Integer[] boxedArray(final int[] array) {
    return Arrays.stream(array).boxed().toArray(Integer[]::new);
  }
}
