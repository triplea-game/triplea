package games.strategy.net.websocket.transport;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.net.websocket.transport.MessageSignature.Purpose;
import java.security.KeyPair;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.triplea.http.client.lobby.game.relay.Ed25519;

class MessageSignatureTest {
  private static final String CONNECTION = "00000000-0000-0001-0000-000000000002";

  private final KeyPair keys = Ed25519.generateKeyPair();

  private MessageSignature sign(final String payload) {
    return MessageSignature.sign(
        keys.getPrivate(),
        "pass",
        Purpose.GAME_MESSAGE,
        "game",
        "recipient",
        CONNECTION,
        7,
        3,
        MessageSignature.hash(payload));
  }

  /** Members of one game can run different versions. The signature was made with openssl. */
  @Test
  @DisplayName("The text of a signature stays the same between versions")
  void formatIsStable() {
    final MessageSignature signature =
        MessageSignature.sign(
            Ed25519.parsePrivateKey(
                "MC4CAQAwBQYDK2VwBCIEICrezaGbfYKiuhM9qW2BF97hk+N1hODoGIqsCIMdg0Fj"),
            "pass",
            Purpose.GAME_MESSAGE,
            "game",
            "recipient",
            CONNECTION,
            7,
            3,
            MessageSignature.hash("payload"));

    assertThat(signature.toText())
        .isEqualTo(
            "triplea-relay-game-message.00000000-0000-0001-0000-000000000002.7.3."
                + "IPKf0yHXQcLbDhAZ16BCSNKelMg/mkdwNcvVeh/AnA1YysLrm5fv+Ou3sXfFQba2"
                + "Bnzwxj8Q0/Dq0KKxFbMVCQ==");
  }

  @Test
  @DisplayName("A signature that travelled as text is valid for what was signed")
  void validAfterTravelling() {
    final MessageSignature received =
        MessageSignature.parse(sign("payload").toText()).orElseThrow();

    assertThat(received.isValid(keys.getPublic(), "pass", "game", "recipient", "payload")).isTrue();
    assertThat(received.connection()).isEqualTo(CONNECTION);
    assertThat(received.sentToAll()).isEqualTo(7);
    assertThat(received.sentToRecipient()).isEqualTo(3);
  }

  @Test
  @DisplayName("A signature is not valid for another sender, pass, game, recipient or payload")
  void coversWhatIsNotInItsText() {
    final MessageSignature signature = sign("payload");

    assertThat(
            signature.isValid(
                Ed25519.generateKeyPair().getPublic(), "pass", "game", "recipient", "payload"))
        .isFalse();
    assertThat(signature.isValid(keys.getPublic(), "other pass", "game", "recipient", "payload"))
        .isFalse();
    assertThat(signature.isValid(keys.getPublic(), "pass", "game2", "recipient", "payload"))
        .isFalse();
    assertThat(signature.isValid(keys.getPublic(), "pass", "game", "everyone", "payload"))
        .isFalse();
    assertThat(signature.isValid(keys.getPublic(), "pass", "game", "recipient", "Payload"))
        .isFalse();
    assertThat(signature.isValid(keys.getPublic(), "pass", "game", "recipient", null)).isFalse();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "triplea-relay-checkpoint.00000000-0000-0001-0000-000000000002.7.3.",
        "triplea-relay-game-message.00000000-0000-0001-0000-000000000003.7.3.",
        "triplea-relay-game-message.00000000-0000-0001-0000-000000000002.8.3.",
        "triplea-relay-game-message.00000000-0000-0001-0000-000000000002.7.4."
      })
  @DisplayName("A signature is not valid once purpose, connection or a count was changed")
  void coversItsOwnText(final String changedStart) {
    final MessageSignature changed =
        MessageSignature.parse(changedStart + sign("payload").signature()).orElseThrow();

    assertThat(changed.isValid(keys.getPublic(), "pass", "game", "recipient", "payload")).isFalse();
  }

  /** Both are the same bytes in UTF-8, but not the same text. */
  @Test
  @DisplayName("A '?' cannot be exchanged for a character that UTF-8 cannot encode")
  void halfSurrogatePairIsNotAQuestionMark() {
    final MessageSignature signature = sign("attack?");

    assertThat(signature.isValid(keys.getPublic(), "pass", "game", "recipient", "attack\uD800"))
        .isFalse();
    assertThat(MessageSignature.asSent("attack\uD800")).isEqualTo("attack?");
    assertThat(MessageSignature.asSent("\uD83D\uDE00\u00E9")).isEqualTo("\uD83D\uDE00\u00E9");
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(
      strings = {
        "",
        "....",
        "other-purpose.00000000-0000-0001-0000-000000000002.1.1.AAAA",
        "triplea-relay-hello.connection.1.1.AAAA",
        "triplea-relay-hello.00000000-0000-0001-0000-000000000002.one.1.AAAA",
        "triplea-relay-hello.00000000-0000-0001-0000-000000000002.1.1.%",
        "triplea-relay-hello.00000000-0000-0001-0000-000000000002.1.1"
      })
  void textThatIsNoSignatureIsNotRead(final String text) {
    assertThat(MessageSignature.parse(text)).isEmpty();
  }

  @Test
  @DisplayName("A signature of the wrong length is not valid, rather than an error")
  void shortSignature() {
    final MessageSignature signature =
        MessageSignature.parse("triplea-relay-hello.00000000-0000-0001-0000-000000000002.1.1.AAAA")
            .orElseThrow();

    assertThat(signature.isValid(keys.getPublic(), "pass", "game", "recipient", "payload"))
        .isFalse();
  }
}
