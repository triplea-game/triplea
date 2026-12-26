package games.strategy.engine.message;

import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.Mockito.mock;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import games.strategy.engine.chat.IChatChannel;
import games.strategy.engine.chat.IChatController;
import games.strategy.engine.data.DefaultNamed;
import games.strategy.engine.framework.startup.mc.IObserverWaitingToJoin;
import games.strategy.engine.framework.startup.mc.ServerModel;
import games.strategy.net.INode;
import games.strategy.net.Messengers;
import games.strategy.net.Node;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.Collection;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.triplea.http.client.web.socket.messages.MessageType;

/**
 * What the receiver does with each message. {@code calls.txt} lists who may send it, and the call
 * that the message in its fixture leads to, with what the receiver found in its own game for the
 * names in the message.
 */
class MessageHandlersTest {
  private static final Map<String, GameMessageType<?>> messageTypes =
      WireMessageTypes.findAll().stream()
          .collect(toMap(MessageType::getMessageTypeId, type -> type));
  private static final Map<String, JsonObject> payloads =
      WireCompatibilityFixtureTest.fixtureNames()
          .map(WireCompatibilityFixtureTest::readFixture)
          .collect(
              toMap(
                  fixture -> fixture.get("type").getAsString(),
                  fixture -> fixture.getAsJsonObject("payload"),
                  (first, second) -> first));

  private static final JsonReceiver receiver = new JsonReceiver();

  @BeforeAll
  static void prepareReceiver() {
    registerHandlers(receiver.getMessengers());
  }

  @BeforeEach
  void setSender() {
    MessageContext.setSenderNodeForThread(
        new Node("sender", InetAddress.getLoopbackAddress(), 3300));
  }

  @AfterEach
  void clearSender() {
    MessageContext.setSenderNodeForThread(null);
  }

  private static Stream<Arguments> calls() {
    return WireCompatibilityFixtureTest.readResourceLines("/wire-compatibility/calls.txt").stream()
        .map(line -> line.split(": | ", 3))
        .map(Arguments::of);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("calls")
  void messageLeadsToCall(final String label, final String rule, final String expectedCall) {
    final MessageType<?> type = messageTypes.get(label);
    final var message =
        (GameMessage) new Gson().fromJson(payloads.get(label), type.getPayloadType());

    assertThatThrownBy(() -> receiver.handle(message, newImplementor(type.getPayloadType())))
        .isInstanceOf(Called.class)
        .hasMessage(expectedCall);
  }

  private static Stream<Arguments> messagesWithLongTexts() {
    final String text = "x".repeat(10_000);
    return Stream.of(
        arguments(new IChatChannel.ChatMessage(text), "chatOccurred(%s)", 200),
        arguments(new IChatController.SetChatStatusMessage(text), "setStatus(%s)", 200),
        arguments(
            new IObserverWaitingToJoin.CannotJoinGameRequest(text), "cannotJoinGame(%s)", 1000));
  }

  @ParameterizedTest
  @MethodSource("messagesWithLongTexts")
  void longTextIsCut(final GameMessage message, final String call, final int maxLength) {
    final String text = "x".repeat(maxLength - 3) + "...";

    assertThatThrownBy(() -> receiver.handle(message, newImplementor(message.getClass())))
        .hasMessage(String.format(call, text));
  }

  /** Replies have no handler. */
  @Test
  void everyMessageButTheRepliesIsListedWithWhoMaySendIt() {
    assertThat(calls().map(call -> call.get()[0] + " " + call.get()[1]))
        .containsExactlyInAnyOrderElementsOf(
            messageTypes.values().stream()
                .filter(type -> type.getSenderRule() != SenderRule.REPLY)
                .map(type -> type.getMessageTypeId() + " " + type.getSenderRule())
                .toList());
  }

  @Test
  void onlyRepliesAreForTheNodeThatWasAsked() {
    assertThat(messageTypes.values())
        .allSatisfy(
            type ->
                assertThat(type.getSenderRule() == SenderRule.REPLY)
                    .as(type.getMessageTypeId())
                    .isEqualTo(
                        type.getMessageTypeId().endsWith("Response")
                            || type.getMessageTypeId().equals("reply.voidAck")));
  }

  /** Throws what it is called with. */
  private static Object newImplementor(final Class<?> messageType) {
    return mock(
        messageType.getEnclosingClass(),
        invocation -> {
          // Fails for a call that can't be sent, as a message still is one
          RemoteInterfaceHelper.getNumber(invocation.getMethod());
          throw new Called(invocation.getMethod().getName(), invocation.getArguments());
        });
  }

  private static void registerHandlers(final Messengers messengers) {
    IChatChannel.registerHandlers(messengers);
    IChatController.registerHandlers(messengers);
    ServerModel.registerMessageHandlers(messengers);
  }

  private static class Called extends RuntimeException {
    private static final long serialVersionUID = 1L;

    Called(final String method, final Object[] arguments) {
      super(method + Stream.of(arguments).map(Called::describe).collect(joining(", ", "(", ")")));
    }

    private static String describe(final Object value) {
      return switch (value) {
        case DefaultNamed named -> named.getName();
        case INode node -> node.getName();
        case Collection<?> values ->
            values.stream().map(Called::describe).collect(joining(", ", "[", "]"));
        case Map<?, ?> values ->
            values.entrySet().stream()
                .map(entry -> describe(entry.getKey()) + "=" + describe(entry.getValue()))
                .sorted()
                .collect(joining(", ", "{", "}"));
        case byte[] bytes -> Arrays.toString(bytes);
        case null, default -> String.valueOf(value).strip().replace('\n', ' ');
      };
    }
  }
}
