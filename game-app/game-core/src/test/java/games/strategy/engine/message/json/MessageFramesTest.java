package games.strategy.engine.message.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import games.strategy.net.INode;
import games.strategy.net.Node;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MessageFramesTest {
  private static final INode SENDER = Node.NULL_NODE;

  @Test
  void frameIsAnObjectNamedByItsLabel() {
    final String json = "{\"hasEndPointImplementor\":{\"endPointName\":\"chat\"}}";

    assertThat(MessageFrames.toJson(new HasEndPointImplementor("chat"))).isEqualTo(json);
    assertThat(MessageFrames.read(json, SENDER)).contains(new HasEndPointImplementor("chat"));
  }

  /** The host passes on what it gets, in several envelopes, so it must not grow each time. */
  @Test
  void frameTakesNoMoreRoomThanItsContent() {
    assertThat(MessageFrames.toJson(new HasEndPointImplementor("<>&='")))
        .isEqualTo("{\"hasEndPointImplementor\":{\"endPointName\":\"<>&='\"}}");
  }

  /** So that a later version can add a field. */
  @Test
  void unknownFieldIsIgnored() {
    assertThat(
            MessageFrames.read(
                "{\"hasEndPointImplementor\":{\"endPointName\":\"chat\",\"new\":[{}]}}", SENDER))
        .contains(new HasEndPointImplementor("chat"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "null",
        "hello",
        "[]",
        "{}",
        // the start of a Java object, in Base64
        "rO0ABXNy",
        // truncated
        "{\"hasEndPointImplementor\":{\"endPointName\":\"ch",
        "{\"hasEndPointImplementor\":{\"endPointName\":\"chat\"}",
        // more than one frame
        "{\"hasEndPointImplementor\":{\"endPointName\":\"chat\"}} {}",
        "{\"hasEndPointImplementor\":{\"endPointName\":\"a\"},"
            + "\"noLongerHasEndPointImplementor\":{\"endPointName\":\"a\"}}",
        // labels that don't exist
        "{\"unknown\":{}}",
        "{\"games.strategy.engine.message.HubInvoke\":{}}",
        // content of the wrong kind, or without a part that is needed
        "{\"hasEndPointImplementor\":null}",
        "{\"hasEndPointImplementor\":\"chat\"}",
        "{\"hasEndPointImplementor\":{}}",
        "{\"noLongerHasEndPointImplementor\":{}}",
        "{\"hubInvoke\":{\"endPointName\":\"chat\"}}",
        "{\"hubInvoke\":{\"message\":{}}}",
        "{\"hubInvoke\":{\"methodCallId\":\"1\",\"endPointName\":\"chat\",\"message\":{}}}",
        "{\"spokeInvoke\":{\"endPointName\":\"chat\",\"message\":{}}}",
        "{\"spokeInvoke\":{\"endPointName\":\"chat\",\"message\":{},\"invoker\":{\"name\":\"a\"}}}",
        "{\"hubInvocationResults\":{}}",
        "{\"spokeInvocationResults\":{}}",
      })
  void refusesWhatIsNoFrame(final String json) {
    assertThat(MessageFrames.read(json, SENDER)).isEmpty();
  }

  @Test
  void refusesNothing() {
    assertThat(MessageFrames.read(null, SENDER)).isEmpty();
  }

  @Test
  void refusesAFrameThatIsTooLong() {
    final String name = "a".repeat(15 * 1024 * 1024);

    assertThat(
            MessageFrames.read(
                "{\"hasEndPointImplementor\":{\"endPointName\":\"" + name + "\"}}", SENDER))
        .isEmpty();
    assertThatThrownBy(() -> MessageFrames.toJson(new HasEndPointImplementor(name)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Too long to send: hasEndPointImplementor");
  }

  /** An unknown field is skipped without looking at its content, but not to any depth. */
  @Test
  void refusesAFrameThatNestsTooDeeply() {
    final int depth = 100_000;
    final String deep = "[".repeat(depth) + "]".repeat(depth);

    assertThat(
            MessageFrames.read(
                "{\"hasEndPointImplementor\":{\"endPointName\":\"chat\",\"new\":" + deep + "}}",
                SENDER))
        .isEmpty();
  }
}
