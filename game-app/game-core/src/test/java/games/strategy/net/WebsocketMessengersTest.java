package games.strategy.net;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.google.gson.Gson;
import games.strategy.engine.message.ConnectionLostException;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.RemoteFailureException;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.RemoteNotFoundException;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.json.HasEndPointImplementor;
import games.strategy.engine.message.json.HubInvocationResults;
import games.strategy.engine.message.json.HubInvoke;
import games.strategy.engine.message.json.MessageFrames;
import games.strategy.engine.message.json.MessageRefusedException;
import games.strategy.engine.message.json.SpokeInvocationResults;
import games.strategy.engine.message.json.SpokeInvoke;
import games.strategy.engine.message.wire.NodeData;
import games.strategy.net.websocket.transport.WebsocketClientMessenger;
import games.strategy.net.websocket.transport.WebsocketServerMessenger;
import java.io.Serializable;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.triplea.game.server.GameRelayServer;
import org.triplea.http.client.web.socket.MessageEnvelope;

/** A blocking request hangs over the relay if replies are handled on the wrong thread. */
class WebsocketMessengersTest extends AbstractMessengersTest {
  private static GameRelayServer relay;
  private static URI relayUri;

  final String gameId = UUID.randomUUID().toString();

  @BeforeAll
  static void startRelay() throws Exception {
    relay = new GameRelayServer(0);
    relay.start();
    relayUri = GameRelayServer.createLocalhostConnectionUri(relay.getPort());
  }

  @AfterAll
  static void stopRelay() {
    relay.stop();
  }

  @Override
  IServerMessenger newServerMessenger() throws Exception {
    return new WebsocketServerMessenger(relayUri, gameId, "host");
  }

  @Override
  IClientMessenger newClientMessenger(final String name) throws Exception {
    return new WebsocketClientMessenger(relayUri, gameId, name);
  }

  /** A whole game takes most of what fits into one answer. */
  @Test
  void answerOfTheHostCanBeAsLongAsAFrame() {
    final String longest = "x".repeat(MessageFrames.MAX_LENGTH - 1000);
    server.registerRemote((TestRemote) text -> longest, REMOTE);

    assertThat(ask(client, "hello")).hasSameSizeAs(longest);
  }

  @Test
  void answerThatIsTooLongToSendIsAnError() {
    final String tooLong = "x".repeat(MessageFrames.MAX_LENGTH);
    server.registerRemote((TestRemote) text -> tooLong, REMOTE);

    assertThatThrownBy(() -> ask(client, "hello"))
        .hasCauseInstanceOf(RemoteFailureException.class)
        .hasStackTraceContaining("Too long to send");
  }

  @Test
  void onlyTheClientThatWasAskedCanReply() {
    final CountDownLatch letClientAnswer = new CountDownLatch(1);
    final HostsQuestion question = askClientToWaitFor(letClientAnswer);
    server.registerRemote((TestRemote) text -> text, OTHER_REMOTE);

    client2.sendToServer(
        new HubInvocationResults(question.id, new TextResponse("from client2").toEnvelope(), null));
    askOtherRemote(client2, UUID.randomUUID());
    letClientAnswer.countDown();

    assertThat(question.answer.join()).isEqualTo("wait");
  }

  @Test
  void requestWithTheIdOfAnotherOneIsRefused() {
    final CountDownLatch testDone = new CountDownLatch(1);
    final HostsQuestion question = askClientToWaitFor(testDone);
    server.registerRemote((TestRemote) text -> text, OTHER_REMOTE);

    final SpokeInvocationResults reply = askOtherRemote(client, question.id);
    client.shutDown();

    assertThat(reply.error().toException()).isInstanceOf(MessageRefusedException.class);
    assertThatThrownBy(question.answer::join)
        .as("the host still knew that it was waiting for the client")
        .hasRootCauseInstanceOf(ConnectionLostException.class);
    testDone.countDown();
  }

  @Test
  void messageIsNotAskedForWithoutASubscriberOnAnotherNode() {
    final List<List<String>> hostReceived = subscribe(server);

    sendWithLocalCall(
        () -> {
          throw new AssertionError("nobody receives the message");
        });

    assertThat(hostReceived).containsExactly(List.of("call"));
  }

  @Test
  void messageIsAskedForWhileBroadcastsAreHeld() {
    server.holdBroadcasts(CHANNEL, client.getLocalNode());
    sendWithLocalCall(() -> new LinesMessage(lines("message")));

    final List<List<String>> received = subscribe(client);

    await().untilAsserted(() -> assertThat(received).containsExactly(List.of("message")));
  }

  private void sendWithLocalCall(final Supplier<GameMessage> message) {
    server.sendChannelMessage(
        CHANNEL, message, (final TestChannel channel) -> channel.receive(List.of("call")));
  }

  @Test
  void arrivalActionRunsBeforeLaterMessagesAreHandled() {
    final CountDownLatch testDone = new CountDownLatch(1);
    final List<String> arrived = new CopyOnWriteArrayList<>();
    client.registerArrivalAction(LinesMessage.TYPE, message -> arrived.addAll(message.lines));
    client.registerChannelSubscriber((TestChannel) lines -> awaitQuietly(testDone), CHANNEL);
    client.registerRemote((TestRemote) text -> text + arrived, REMOTE);
    awaitHostKnowsRemote();

    broadcast(server, "first");
    broadcast(server, "second");

    assertThat(askClient(client, "arrived: ")).isEqualTo("arrived: [first, second]");
    testDone.countDown();
  }

  @Test
  void failingArrivalActionDoesNotStopTheMessage() {
    client.registerArrivalAction(
        LinesMessage.TYPE,
        message -> {
          throw new IllegalStateException("not prepared");
        });
    final List<List<String>> received = subscribe(client);

    await()
        .until(
            () -> {
              broadcast(server, "go");
              return !received.isEmpty();
            });
    assertThat(client.isConnected()).isTrue();
  }

  @Test
  void requestWithAnUnknownLabelIsAnsweredWithAnError() {
    server.registerRemote((TestRemote) text -> text, REMOTE);

    assertThatThrownBy(
            () -> client.invokeRemoteMessage(REMOTE, new UnknownMessage(), TextResponse.TYPE))
        .hasCauseInstanceOf(RemoteFailureException.class)
        .hasStackTraceContaining("Unknown message: test.unknown");
    assertThat(ask(client, "next")).isEqualTo("next");
  }

  @Test
  void requestWithOtherContentThanItsLabelSaysIsAnsweredWithAnError() {
    client.registerRemote((TestRemote) text -> text, REMOTE);
    awaitHostKnowsRemote();

    assertThatThrownBy(
            () ->
                server.invokeRemoteMessage(
                    client.getLocalNode(), REMOTE, new MalformedRequest(), TextResponse.TYPE))
        .hasCauseInstanceOf(RemoteFailureException.class)
        .hasStackTraceContaining("Not the content of a message test.textRequest");
    assertThat(askClient(client, "next")).isEqualTo("next");
  }

  @Test
  void refusedBroadcastIsDroppedAndTheNextOneArrives() {
    final List<List<String>> received = subscribe(server);
    final List<String> arrived = new CopyOnWriteArrayList<>();
    server.registerArrivalAction(LinesMessage.TYPE, message -> arrived.addAll(message.lines));

    client.sendChannelMessage(CHANNEL, new UnknownMessage());
    client.sendChannelMessage(CHANNEL, new MalformedLinesMessage());
    broadcast(client, "next");

    await().until(() -> !received.isEmpty());
    assertThat(received).containsExactly(List.of("next"));
    assertThat(arrived).containsExactly("next");
  }

  /** A client can address another one, without the host that says who sent a message. */
  @Test
  void callThatDoesNotComeThroughTheHostIsDropped() {
    final List<List<String>> received2 = subscribe(client2);

    await()
        .until(
            () -> {
              client.send(
                  new SpokeInvoke(
                      null,
                      CHANNEL.getName(),
                      new EngineMessage().toEnvelope(),
                      NodeData.of(server.getLocalNode())),
                  client2.getLocalNode());
              broadcast(client, "next");
              return !received2.isEmpty();
            });

    assertThat(received2).containsOnly(List.of("next"));
  }

  @Test
  void frameThatOneClientAddressesToAnotherIsDropped() {
    final List<String> received2 = new CopyOnWriteArrayList<>();
    client2.addMessageListener((frame, from) -> received2.add(from.getName() + " sent " + frame));
    final Serializable frame = new HasEndPointImplementor("name");

    client.send(frame, client2.getLocalNode());
    // Messages arrive in order, so the host has seen the frame when it answers this
    server.registerRemote((TestRemote) text -> text, REMOTE);
    ask(client, "next");
    server.send(frame, client2.getLocalNode());

    await().until(() -> !received2.isEmpty());
    assertThat(received2).containsExactly(server.getLocalNode().getName() + " sent " + frame);
  }

  @Test
  void replyOfAnotherTypeThanExpectedIsAFailure() {
    server.registerRemote((TestRemote) text -> text, REMOTE);
    server.registerMessageHandler(
        TextRequest.TYPE, (request, implementor) -> new LinesMessage(lines(request.text)));

    assertThatThrownBy(() -> ask(client, "hello"))
        .hasStackTraceContaining("Expected a message test.textResponse, but got test.lines");
    assertThat(client.isConnected()).isTrue();
  }

  private static <T extends Serializable> CompletableFuture<T> nextFrame(
      final Messengers receiver, final Class<T> type) {
    final CompletableFuture<T> next = new CompletableFuture<>();
    receiver.addMessageListener(
        (frame, from) -> {
          if (type.isInstance(frame)) {
            next.complete(type.cast(frame));
          }
        });
    return next;
  }

  @Test
  void broadcastOfAClientThatIsTooLongIsDropped() {
    final List<List<String>> hostReceived = subscribe(server);
    final List<List<String>> received2 = subscribe(client2);

    await()
        .until(
            () -> {
              broadcast(client, "<".repeat(10_001));
              broadcast(client, "next");
              return !hostReceived.isEmpty() && !received2.isEmpty();
            });
    assertThat(hostReceived).containsOnly(List.of("next"));
    assertThat(received2).containsOnly(List.of("next"));

    broadcast(server, "<".repeat(10_001));
    await().until(() -> received2.contains(List.of("<".repeat(10_001))));
  }

  @ParameterizedTest
  @CsvSource({"10001, 1", "1, 10001", "5001, 5001"})
  void broadcastOfAClientWithLongNamesIsNotPassedOn(final int labelLength, final int nameLength) {
    final RemoteName longChannel = new RemoteName("n".repeat(nameLength), TestChannel.class);
    client2.registerChannelSubscriber((TestChannel) lines -> {}, longChannel);
    subscribe(client2);
    client2.registerRemote((TestRemote) text -> text, REMOTE);
    awaitKnown(client2);
    final List<String> passedOn = new CopyOnWriteArrayList<>();
    client2.addMessageListener(
        (frame, from) -> {
          if (frame instanceof SpokeInvoke invoke && !invoke.endPointName().equals("remote")) {
            passedOn.add(invoke.message().getMessageTypeId());
          }
        });

    for (final String label : List.of("l".repeat(labelLength), "short")) {
      final MessageEnvelope message =
          new Gson()
              .fromJson("{'messageTypeId':'" + label + "','payload':'{}'}", MessageEnvelope.class);
      client.sendToServer(
          new HubInvoke(
              null, label.equals("short") ? CHANNEL.getName() : longChannel.getName(), message));
    }

    await().until(() -> !passedOn.isEmpty());
    assertThat(passedOn).containsExactly("short");
  }

  @Test
  void requestOrReplyOfAClientThatIsTooLongIsRefused() {
    final TestRemote repeatForAMillion = text -> text.equals("<") ? "<".repeat(1_000_000) : text;
    server.registerRemote(repeatForAMillion, REMOTE);
    client.registerRemote(repeatForAMillion, REMOTE);
    awaitHostKnowsRemote();

    assertThatThrownBy(() -> ask(client, "<".repeat(1_000_000)))
        .hasCauseInstanceOf(MessageRefusedException.class);
    assertThatThrownBy(() -> askClient(client, "<"))
        .hasCauseInstanceOf(MessageRefusedException.class);
    assertThat(ask(client, "<")).as("the host may reply that much").hasSize(1_000_000);
    assertThat(askClient(client, "next")).isEqualTo("next");
  }

  @Test
  void hostSpeaksForTheEngine() {
    final List<List<String>> received = subscribe(client);
    client.registerRemote((TestRemote) text -> text, REMOTE);
    awaitHostKnowsRemote();

    server.sendChannelMessage(CHANNEL, new EngineMessage());

    assertThat(
            server.invokeRemoteMessage(
                    client.getLocalNode(), REMOTE, new EngineRequest(), TextResponse.TYPE)
                .text)
        .isEqualTo("from the engine");
    await().untilAsserted(() -> assertThat(received).containsExactly(List.of("from the engine")));
  }

  @Test
  void requestThatOnlyTheEngineMaySendIsRefusedFromAClient() {
    final List<String> answered = new CopyOnWriteArrayList<>();
    server.registerRemote(
        (TestRemote)
            text -> {
              answered.add(text);
              return text;
            },
        REMOTE);

    assertThatThrownBy(
            () -> client.invokeRemoteMessage(REMOTE, new EngineRequest(), TextResponse.TYPE))
        .hasCauseInstanceOf(MessageRefusedException.class);
    assertThat(ask(client, "next")).isEqualTo("next");
    assertThat(answered).containsExactly("next");
  }

  @Test
  void broadcastThatOnlyTheEngineMaySendIsDroppedFromAClient() {
    final List<List<String>> hostReceived = subscribe(server);
    final List<List<String>> received2 = subscribe(client2);
    final List<String> arrivals = new CopyOnWriteArrayList<>();
    server.registerArrivalAction(EngineMessage.TYPE, message -> arrivals.add("on the host"));
    client2.registerArrivalAction(EngineMessage.TYPE, message -> arrivals.add("on a client"));

    await()
        .until(
            () -> {
              client.sendChannelMessage(CHANNEL, new EngineMessage());
              broadcast(client, "next");
              return !hostReceived.isEmpty() && !received2.isEmpty();
            });

    assertThat(hostReceived).containsOnly(List.of("next"));
    assertThat(received2).containsOnly(List.of("next"));
    assertThat(arrivals).isEmpty();
  }

  @Test
  void contentOfARefusedMessageIsNotRead() {
    server.registerRemote((TestRemote) text -> text, REMOTE);

    assertThatThrownBy(
            () ->
                client.invokeRemoteMessage(REMOTE, new MalformedEngineRequest(), TextResponse.TYPE))
        .as("the reason is the sender, not the content")
        .hasCauseInstanceOf(MessageRefusedException.class);
  }

  /** No node has a handler for it. */
  private static final class UnknownMessage implements GameMessage {
    static final GameMessageType<UnknownMessage> TYPE =
        GameMessageType.of("test.unknown", SenderRule.ANYONE, UnknownMessage.class);
  }

  private static final class MalformedRequest implements GameMessage {
    static final GameMessageType<MalformedRequest> TYPE =
        GameMessageType.of(
            TextRequest.TYPE.getMessageTypeId(), SenderRule.ANYONE, MalformedRequest.class);
    final List<String> text = List.of("a list", "rather than a text");
  }

  private static final class MalformedLinesMessage implements GameMessage {
    static final GameMessageType<MalformedLinesMessage> TYPE =
        GameMessageType.of(
            LinesMessage.TYPE.getMessageTypeId(), SenderRule.ANYONE, MalformedLinesMessage.class);
    final int lines = 1;
  }

  /** The host has asked the client, which doesn't answer yet. */
  private HostsQuestion askClientToWaitFor(final CountDownLatch latch) {
    client.registerRemote(
        (TestRemote)
            text -> {
              if (text.equals("wait")) {
                awaitQuietly(latch);
              }
              return text;
            },
        REMOTE);
    awaitHostKnowsRemote();
    final CompletableFuture<SpokeInvoke> question = nextFrame(client, SpokeInvoke.class);
    final CompletableFuture<String> answer =
        CompletableFuture.supplyAsync(() -> askClient(client, "wait"));
    return new HostsQuestion(question.join().methodCallId(), answer);
  }

  private record HostsQuestion(UUID id, CompletableFuture<String> answer) {}

  private static SpokeInvocationResults askOtherRemote(final Messengers asking, final UUID id) {
    final var reply = nextFrame(asking, SpokeInvocationResults.class);
    asking.sendToServer(
        new HubInvoke(id, OTHER_REMOTE.getName(), new TextRequest("hello").toEnvelope()));
    return reply.join();
  }

  @Test
  void subscriberOnTheSendersNodeGetsTheCallAndOthersTheMessage() {
    final List<List<String>> hostReceived = subscribe(server);
    final List<List<String>> received = subscribe(client);

    await()
        .until(
            () -> {
              sendWithLocalCall(() -> new LinesMessage(lines("message")));
              return !received.isEmpty();
            });

    assertThat(hostReceived).containsOnly(List.of("call"));
    assertThat(received).containsOnly(List.of("message"));
  }

  @Test
  void onlyTheHostAnswersTheRequestOfAClient() {
    client2.registerRemote((TestRemote) text -> text + " from client2", REMOTE);
    awaitKnown(client2);

    assertThatThrownBy(() -> ask(client, "hello"))
        .hasCauseInstanceOf(RemoteNotFoundException.class);
    server.registerRemote((TestRemote) text -> text + " from host", REMOTE);
    assertThat(ask(client, "hello")).isEqualTo("hello from host");
  }

  @Test
  void onlyTheClientThatTheHostAsksAnswers() {
    client.registerRemote((TestRemote) text -> text + " from client", REMOTE);
    client2.registerRemote((TestRemote) text -> text + " from client2", REMOTE);
    awaitKnown(client);
    awaitKnown(client2);

    assertThat(askClient(client, "hello")).isEqualTo("hello from client");
    assertThat(askClient(client2, "hello")).isEqualTo("hello from client2");
  }

  private static final class MalformedEngineRequest implements GameMessage {
    static final GameMessageType<MalformedEngineRequest> TYPE =
        GameMessageType.of(
            EngineRequest.TYPE.getMessageTypeId(), SenderRule.ENGINE, MalformedEngineRequest.class);
    final List<String> text = List.of("a list", "rather than a text");
  }
}
