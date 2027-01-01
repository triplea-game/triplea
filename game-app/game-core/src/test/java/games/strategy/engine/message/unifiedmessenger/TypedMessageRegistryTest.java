package games.strategy.engine.message.unifiedmessenger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.wire.SavedJson;
import games.strategy.engine.message.wire.VoidAck;
import javax.annotation.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.triplea.http.client.web.socket.MessageEnvelope;

class TypedMessageRegistryTest {
  private final TypedMessageRegistry registry = new TypedMessageRegistry();

  @Test
  void messageIsCarriedOutByTheHandlerThatWasRegisteredLast() {
    final GameMessage reply = new VoidAck();
    registry.register(MessageA.TYPE, (message, implementor) -> new VoidAck());
    registry.register(MessageA.TYPE, (message, implementor) -> reply);

    assertThat(registry.handle(new MessageA(), "endpoint")).isSameAs(reply);
  }

  @Test
  void handlerGetsTheMessageAndTheEndpoint() {
    final GameMessage message = new MessageA();
    registry.register(
        MessageA.TYPE,
        (final MessageA received, final String endpoint) -> {
          assertThat(received).isSameAs(message);
          assertThat(endpoint).isEqualTo("endpoint");
          return received;
        });

    assertThat(registry.handle(message, "endpoint")).isSameAs(message);
  }

  @Test
  void messageWithoutAHandlerIsRefused() {
    registry.register(MessageA.TYPE, (message, implementor) -> message);

    assertThatThrownBy(() -> registry.handle(new MessageB(), "endpoint"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("test.b");
  }

  @Test
  void labelThatAnotherMessageUsesIsRefused() {
    registry.register(MessageA.TYPE, (message, implementor) -> message);

    assertThatThrownBy(
            () ->
                registry.register(
                    GameMessageType.of("test.a", SenderRule.ANYONE, MessageC.class),
                    (message, implementor) -> message))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("test.a");
  }

  @Test
  void readsAMessageByItsLabel() {
    registry.register(
        GameMessageType.of("test.a", SenderRule.ANYONE, MessageA.class),
        (message, implementor) -> null);
    registry.register(
        GameMessageType.of("test.b", SenderRule.ANYONE, MessageB.class),
        (message, implementor) -> null);

    assertThat(registry.read(envelope("test.a", "{'text':'hello'}")))
        .isInstanceOfSatisfying(MessageA.class, a -> assertThat(a.text).isEqualTo("hello"));
    assertThat(registry.read(envelope("test.b", "{}"))).isInstanceOf(MessageB.class);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "test.b",
        "",
        "java.util.ArrayList",
        "games.strategy.engine.message.unifiedmessenger.TypedMessageRegistryTest$MessageA"
      })
  void refusesAnUnknownLabel(final String label) {
    registry.register(
        GameMessageType.of("test.a", SenderRule.ANYONE, MessageA.class),
        (message, implementor) -> null);

    assertThatThrownBy(() -> registry.read(envelope(label, "{}")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Unknown message: " + label);
  }

  @Test
  void refusesAMessageWithoutALabel() {
    assertThatThrownBy(() -> registry.read(envelope(null, "{}")))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(
      strings = {"", "null", "hello", "[]", "{'text':'hel", "{'text':{}}", "{'text':'a'} {}"})
  void refusesOtherContentThanTheLabelSays(final @Nullable String payload) {
    registry.register(
        GameMessageType.of("test.a", SenderRule.ANYONE, MessageA.class),
        (message, implementor) -> null);

    assertThatThrownBy(() -> registry.read(envelope("test.a", payload)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("test.a");
  }

  /** They could exhaust the stack of the thread that reads all messages. */
  @Test
  void refusesMessagesThatNestTooDeeply() {
    registry.register(
        GameMessageType.of("test.saved", SenderRule.ANYONE, SavedMessage.class),
        (message, implementor) -> null);

    assertThat(registry.read(envelope("test.saved", savedMessageOfDepth(200))))
        .isInstanceOf(SavedMessage.class);
    assertThatThrownBy(() -> registry.read(envelope("test.saved", savedMessageOfDepth(100_000))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Nesting limit 255");
  }

  private static String savedMessageOfDepth(final int depth) {
    return "{'saved':" + "{'a':".repeat(depth - 1) + "1" + "}".repeat(depth);
  }

  /** The way it arrives from another node. */
  private static MessageEnvelope envelope(
      final @Nullable String label, final @Nullable String payload) {
    final JsonObject json = new JsonObject();
    json.addProperty("messageTypeId", label);
    json.addProperty("payload", payload);
    return new Gson().fromJson(json, MessageEnvelope.class);
  }

  private static class SavedMessage extends MessageA {
    SavedJson saved;
  }

  private static class MessageA implements GameMessage {
    static final GameMessageType<MessageA> TYPE =
        GameMessageType.of("test.a", SenderRule.ANYONE, MessageA.class);

    private String text;
  }

  private static class MessageB implements GameMessage {
    static final GameMessageType<MessageB> TYPE =
        GameMessageType.of("test.b", SenderRule.ANYONE, MessageB.class);
  }

  private static class MessageC implements GameMessage {}
}
