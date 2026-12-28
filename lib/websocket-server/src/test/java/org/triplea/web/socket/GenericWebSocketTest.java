package org.triplea.web.socket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import java.net.InetAddress;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.triplea.http.client.web.socket.MessageEnvelope;
import org.triplea.http.client.web.socket.messages.envelopes.ServerErrorMessage;
import org.triplea.java.IpAddressParser;

@SuppressWarnings({"SameParameterValue", "InnerClassMayBeStatic"})
@ExtendWith(MockitoExtension.class)
class GenericWebSocketTest {

  @Mock private WebSocketSession session;

  @Mock private MessageSender messageSender;

  @Mock private WebSocketMessagingBus webSocketMessagingBus;

  @Mock private Predicate<InetAddress> banCheck;

  @InjectMocks private GenericWebSocket genericWebSocket;

  private final Cache<String, AtomicInteger> cache =
      Caffeine.newBuilder().expireAfterWrite(Duration.ofSeconds(60)).build();

  private final ArgumentCaptor<MessageEnvelope> messageCaptor =
      ArgumentCaptor.forClass(MessageEnvelope.class);

  @Test
  void verifyBannedSessionsAreDisconnected() {
    givenOnOpenSessionWithIp("1.1.1.1");
    when(banCheck.test(IpAddressParser.fromString("1.1.1.1"))).thenReturn(true);

    genericWebSocket.onOpen(session);

    verify(webSocketMessagingBus, never()).onOpen(any());
    verify(session).close(any());
  }

  @Test
  void verifyNotBannedSessionsAreSentToMessagingBux() {
    givenOnOpenSessionWithIp("1.1.1.1");
    when(banCheck.test(IpAddressParser.fromString("1.1.1.1"))).thenReturn(false);

    genericWebSocket.onOpen(session);

    verify(webSocketMessagingBus).onOpen(session);
    verify(session, never()).close(any());
  }

  void givenOnOpenSessionWithIp(final String ip) {
    when(session.getRemoteAddress()).thenReturn(IpAddressParser.fromString(ip));
  }

  @Test
  @DisplayName(
      "Verify server responds to a bad message with error and increments bad message tracking")
  void invalidMessageButNotBurned() {
    when(session.getId()).thenReturn("session-1");

    genericWebSocket.onMessage(session, "message", cache);

    verify(messageSender).accept(eq(session), messageCaptor.capture());
    assertThat(messageCaptor.getValue().getMessageTypeId())
        .as(
            "Server should responsd back with an error message, while under the bad message burn limit")
        .isEqualTo(ServerErrorMessage.TYPE.getMessageTypeId());
    assertThat(cache.getIfPresent("session-1").get())
        .as("Verify cache has been populated and incremented")
        .isEqualTo(1);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "null"})
  void emptyMessageIsABadMessage(final String message) {
    when(session.getId()).thenReturn("session-1");

    genericWebSocket.onMessage(session, message, cache);

    assertThat(cache.getIfPresent("session-1").get()).isEqualTo(1);
    verify(webSocketMessagingBus, never()).onMessage(any(), any(), anyInt());
  }

  @Test
  @DisplayName("JSON with a character that must be escaped counts as a bad message")
  void missingEscapeIsABadMessage() {
    when(session.getId()).thenReturn("session-1");
    final String json = new Gson().toJson(new ExampleMessage("a\u0001b").toEnvelope());

    genericWebSocket.onMessage(session, json.replace("\\\\u0001", "\u0001"), cache);

    assertThat(cache.getIfPresent("session-1").get()).isEqualTo(1);
    verify(webSocketMessagingBus, never()).onMessage(any(), any(), anyInt());
  }

  @Test
  @DisplayName("An envelope whose payload cannot be read counts as a bad message")
  void unreadablePayloadIsABadMessage() {
    when(session.getId()).thenReturn("session-1");
    final MessageEnvelope envelope = new ExampleMessage("status").toEnvelope();
    doThrow(new JsonSyntaxException("bad payload"))
        .when(webSocketMessagingBus)
        .onMessage(session, envelope, new Gson().toJson(envelope).length());

    genericWebSocket.onMessage(session, new Gson().toJson(envelope), cache);

    assertThat(cache.getIfPresent("session-1").get()).isEqualTo(1);
  }

  @Test
  void verifyBadMessageCacheIsIncremented() {
    when(session.getId()).thenReturn("session-1");
    givenBadMessageCount(1);

    genericWebSocket.onMessage(session, "message", cache);

    assertThat(cache.getIfPresent("session-1").get())
        .as("Verify cache has been incremented")
        .isEqualTo(2);
  }

  @DisplayName("If a session has hit max bad messages, we ignore all messages from that session")
  @ParameterizedTest
  @MethodSource
  void atMaxBadMessagesWillBurnMessages(final String message) {
    when(session.getId()).thenReturn("session-1");
    givenBadMessageCount(GenericWebSocket.MAX_BAD_MESSAGES + 1);

    genericWebSocket.onMessage(session, message, cache);

    verify(webSocketMessagingBus, never()).onMessage(any(), any(), anyInt());
  }

  @SuppressWarnings("unused")
  private static List<String> atMaxBadMessagesWillBurnMessages() {
    return List.of(
        "invalid json message", new Gson().toJson(new ExampleMessage("valid json").toEnvelope()));
  }

  private void givenBadMessageCount(final int count) {
    cache.put("session-1", new AtomicInteger(count));
  }

  @Test
  @DisplayName("Happy case - Valid messages when under bad message limit are processed")
  void validMessageUnderLimit() {
    when(session.getId()).thenReturn("session-1");
    givenBadMessageCount(1);
    //noinspection ConstantConditions
    assertThat(1 < GenericWebSocket.MAX_BAD_MESSAGES).as("Verify test assumptions").isTrue();

    final var messageEnvelope = new ExampleMessage("status").toEnvelope();

    genericWebSocket.onMessage(session, new Gson().toJson(messageEnvelope));

    verify(webSocketMessagingBus)
        .onMessage(session, messageEnvelope, new Gson().toJson(messageEnvelope).length());
  }

  @Test
  @DisplayName("Bad messages do not affect another player behind the same router")
  void badMessagesCountPerConnection() {
    when(session.getId()).thenReturn("session-1");
    givenBadMessageCount(GenericWebSocket.MAX_BAD_MESSAGES + 1);
    final WebSocketSession other = mock(WebSocketSession.class);
    when(other.getId()).thenReturn("session-2");
    final MessageEnvelope envelope = new ExampleMessage("status").toEnvelope();

    genericWebSocket.onMessage(session, new Gson().toJson(envelope), cache);
    genericWebSocket.onMessage(other, new Gson().toJson(envelope), cache);

    verify(webSocketMessagingBus, never())
        .onMessage(session, envelope, new Gson().toJson(envelope).length());
    verify(webSocketMessagingBus).onMessage(other, envelope, new Gson().toJson(envelope).length());
  }
}
