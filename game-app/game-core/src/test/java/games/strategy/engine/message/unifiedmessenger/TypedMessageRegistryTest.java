package games.strategy.engine.message.unifiedmessenger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.wire.VoidAck;
import org.junit.jupiter.api.Test;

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

  private static class MessageA implements GameMessage {
    static final GameMessageType<MessageA> TYPE =
        GameMessageType.of("test.a", SenderRule.ANYONE, MessageA.class);
  }

  private static class MessageB implements GameMessage {
    static final GameMessageType<MessageB> TYPE =
        GameMessageType.of("test.b", SenderRule.ANYONE, MessageB.class);
  }

  private static class MessageC implements GameMessage {}
}
