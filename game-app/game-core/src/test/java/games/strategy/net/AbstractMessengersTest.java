package games.strategy.net;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import com.google.common.util.concurrent.Uninterruptibles;
import games.strategy.engine.message.ConnectionLostException;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IChannelSubscriber;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.MessageContext;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.RemoteFailureException;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.RemoteNotFoundException;
import games.strategy.engine.message.SenderRule;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import lombok.AllArgsConstructor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.slf4j.LoggerFactory;

/**
 * What the game expects of typed requests and broadcasts between a host and its clients, whichever
 * transport carries them. Each transport runs these tests over a real connection.
 */
@Timeout(30)
abstract class AbstractMessengersTest {
  static final RemoteName REMOTE = new RemoteName("remote", TestRemote.class);
  static final RemoteName OTHER_REMOTE = new RemoteName("other remote", TestRemote.class);
  static final RemoteName CHANNEL = new RemoteName("channel", TestChannel.class);

  Messengers server;
  Messengers client;
  Messengers client2;

  /** Called first, once per test. */
  abstract IServerMessenger newServerMessenger() throws Exception;

  /** Connects to the server messenger of the same test. */
  abstract IClientMessenger newClientMessenger(String name) throws Exception;

  @BeforeEach
  void connect() throws Exception {
    final IServerMessenger serverMessenger = newServerMessenger();
    server = new Messengers(serverMessenger);
    client = new Messengers(newClientMessenger("client"));
    client2 = new Messengers(newClientMessenger("client2"));
    await().until(() -> serverMessenger.getNodes().size() == 3);
    for (final Messengers messengers : List.of(server, client, client2)) {
      messengers.registerMessageHandler(
          TextRequest.TYPE,
          (request, implementor) ->
              new TextResponse(((TestRemote) implementor).answer(request.text)));
      messengers.registerMessageHandler(
          LinesMessage.TYPE,
          (message, implementor) -> {
            ((TestChannel) implementor).receive(message.lines);
            return null;
          });
      messengers.registerMessageHandler(
          EngineRequest.TYPE,
          (request, implementor) ->
              new TextResponse(((TestRemote) implementor).answer("from the engine")));
      messengers.registerMessageHandler(
          EngineMessage.TYPE,
          (message, implementor) -> {
            ((TestChannel) implementor).receive(List.of("from the engine"));
            return null;
          });
    }
  }

  @AfterEach
  void disconnect() {
    client2.shutDown();
    client.shutDown();
    server.shutDown();
  }

  @Test
  void requestFromClientReturnsTheHostsAnswer() {
    final List<INode> senders = new CopyOnWriteArrayList<>();
    server.registerRemote(
        (TestRemote)
            text -> {
              senders.add(MessageContext.getSender());
              return text + " world";
            },
        REMOTE);

    assertThat(ask(client, "hello")).isEqualTo("hello world");
    assertThat(senders).containsExactly(client.getLocalNode());
  }

  @Test
  void requestFromHostReturnsTheClientsAnswer() {
    final List<INode> senders = new CopyOnWriteArrayList<>();
    client.registerRemote(
        (TestRemote)
            text -> {
              senders.add(MessageContext.getSender());
              return text + " world";
            },
        REMOTE);
    awaitHostKnowsRemote();
    senders.clear();

    assertThat(askClient(client, "hello")).isEqualTo("hello world");
    assertThat(senders).containsExactly(server.getLocalNode());
  }

  @Test
  void requestToARemoteOnTheSameNodeReturnsItsAnswer() {
    server.registerRemote((TestRemote) text -> text + " world", REMOTE);

    assertThat(ask(server, "hello")).isEqualTo("hello world");
  }

  @Test
  void exceptionInTheRemoteReachesTheCaller() {
    server.registerRemote(
        (TestRemote)
            text -> {
              throw new IllegalStateException("no " + text);
            },
        REMOTE);

    assertThatThrownBy(() -> ask(client, "hello"))
        .hasCauseInstanceOf(RemoteFailureException.class)
        .rootCause()
        .hasMessageEndingWith("no hello");
    assertThatThrownBy(() -> ask(server, "hello"))
        .as("on the same node, the caller gets the exception itself")
        .hasCauseInstanceOf(IllegalStateException.class)
        .hasRootCauseMessage("no hello");
  }

  @Test
  void exceptionInAClientReachesTheHost() {
    client.registerRemote(
        (TestRemote)
            text -> {
              if (text.equals("fail")) {
                throw new IllegalStateException("no " + text);
              }
              return text;
            },
        REMOTE);
    awaitHostKnowsRemote();

    assertThatThrownBy(() -> askClient(client, "fail"))
        .hasCauseInstanceOf(RemoteFailureException.class)
        .rootCause()
        .hasMessageEndingWith("no fail");
  }

  @Test
  void requestToAnUnregisteredRemoteFails() {
    server.registerRemote((TestRemote) text -> text, REMOTE);
    assertThat(ask(client, "hello")).isEqualTo("hello");
    server.unregisterRemote(REMOTE);

    assertThatThrownBy(() -> ask(client, "hello"))
        .hasCauseInstanceOf(RemoteNotFoundException.class);
    assertThatThrownBy(() -> ask(server, "hello"))
        .hasCauseInstanceOf(RemoteNotFoundException.class);
  }

  @Test
  void remotesOfADisconnectedClientAreGone() {
    client.registerRemote((TestRemote) text -> text, REMOTE);
    awaitHostKnowsRemote();

    client.shutDown();

    await()
        .untilAsserted(
            () ->
                assertThatThrownBy(() -> askClient(client, "hello"))
                    .hasCauseInstanceOf(RemoteNotFoundException.class));
  }

  @Test
  void requestFailsWhenTheAnsweringClientDisconnects() {
    final CountDownLatch asked = new CountDownLatch(1);
    final CountDownLatch testDone = new CountDownLatch(1);
    client.registerRemote(
        (TestRemote)
            text -> {
              if (text.equals("wait")) {
                asked.countDown();
                awaitQuietly(testDone);
              }
              return text;
            },
        REMOTE);
    awaitHostKnowsRemote();

    final CompletableFuture<String> answer =
        CompletableFuture.supplyAsync(() -> askClient(client, "wait"));
    awaitQuietly(asked);
    client.shutDown();

    assertThatThrownBy(answer::join).hasRootCauseInstanceOf(ConnectionLostException.class);
    testDone.countDown();
  }

  @Test
  void requestFailsAtOnceAfterTheConnectionIsLost() {
    server.getServerMessenger().removeConnection(client.getLocalNode());
    await().until(() -> !client.isConnected());

    assertThatThrownBy(() -> ask(client, "hello")).hasRootCauseInstanceOf(IOException.class);
    assertThatThrownBy(() -> ask(client, "again")).hasRootCauseInstanceOf(IOException.class);
  }

  @Test
  void sendingARequestWithoutWaitingReturnsBeforeItIsHandled() {
    final CountDownLatch sent = new CountDownLatch(1);
    final List<String> handled = new CopyOnWriteArrayList<>();
    client.registerRemote(
        (TestRemote)
            text -> {
              if (text.equals("slow")) {
                awaitQuietly(sent);
                handled.add(text);
              }
              return text;
            },
        REMOTE);
    awaitHostKnowsRemote();

    server.sendRemoteMessage(client.getLocalNode(), REMOTE, new TextRequest("slow"));
    assertThat(handled).isEmpty();
    sent.countDown();

    await().untilAsserted(() -> assertThat(handled).containsExactly("slow"));
  }

  @Test
  void broadcastFromHostReachesEveryClient() {
    final List<List<String>> received = subscribe(client);
    final List<List<String>> received2 = subscribe(client2);

    await()
        .until(
            () -> {
              broadcast(server, "go");
              return !received.isEmpty() && !received2.isEmpty();
            });
    assertThat(received).containsOnly(List.of("go"));
    assertThat(received2).containsOnly(List.of("go"));
  }

  @Test
  void broadcastsAreHandledInTheOrderInWhichTheyWereSent() {
    final List<List<String>> received = new CopyOnWriteArrayList<>();
    client.registerChannelSubscriber(
        (TestChannel)
            lines -> {
              if (lines.equals(List.of("0"))) {
                // The later ones would overtake it if they could
                Uninterruptibles.sleepUninterruptibly(Duration.ofMillis(200));
              }
              received.add(lines);
            },
        CHANNEL);
    client.registerRemote((TestRemote) text -> text, REMOTE);
    awaitHostKnowsRemote();

    for (int i = 0; i < 8; i++) {
      broadcast(server, "" + i);
    }

    await().until(() -> received.size() == 8);
    assertThat(received.stream().flatMap(List::stream))
        .containsExactly("0", "1", "2", "3", "4", "5", "6", "7");
  }

  @Test
  void broadcastFromClientReachesHostAndOtherClient() {
    final List<List<String>> hostReceived = subscribe(server);
    final List<List<String>> received2 = subscribe(client2);

    await()
        .until(
            () -> {
              broadcast(client, "go");
              return !hostReceived.isEmpty() && !received2.isEmpty();
            });
    assertThat(hostReceived).containsOnly(List.of("go"));
    assertThat(received2).containsOnly(List.of("go"));
  }

  /**
   * Nobody waits for a broadcast, so the log of its receiver is the only place for a failure. A
   * warning is a window on the player's screen, which only the host may open.
   */
  @Test
  void failureToHandleABroadcastIsAWarningOnlyIfTheHostSentIt() {
    final List<ILoggingEvent> logged = new CopyOnWriteArrayList<>();
    final var appender =
        new AppenderBase<ILoggingEvent>() {
          @Override
          protected void append(final ILoggingEvent event) {
            if (event.getThrowableProxy() != null) {
              logged.add(event);
            }
          }
        };
    appender.start();
    final Logger logger = (Logger) LoggerFactory.getLogger("games.strategy.engine.message");
    logger.setLevel(Level.INFO);
    logger.addAppender(appender);
    client2.registerChannelSubscriber(
        (TestChannel)
            lines -> {
              throw new IllegalStateException("cannot take " + lines);
            },
        CHANNEL);

    try {
      await()
          .until(
              () -> {
                broadcast(client, "from client");
                broadcast(server, "from host");
                return logged.stream().map(ILoggingEvent::getLevel).distinct().count() == 2;
              });
    } finally {
      logger.detachAppender(appender);
      logger.setLevel(null);
    }

    assertThat(logged)
        .extracting(ILoggingEvent::getLevel, event -> event.getThrowableProxy().getMessage())
        .containsOnly(
            tuple(Level.INFO, "cannot take [from client]"),
            tuple(Level.WARN, "cannot take [from host]"));
  }

  @Test
  void broadcastReachesOnlyTheSubscribersOfItsChannel() {
    final RemoteName otherChannel = new RemoteName("other", TestChannel.class);
    final List<List<String>> received = subscribe(server);
    final List<List<String>> otherReceived = new CopyOnWriteArrayList<>();
    server.registerChannelSubscriber((TestChannel) otherReceived::add, otherChannel);

    broadcast(client, "go");
    client.sendChannelMessage(otherChannel, new LinesMessage(lines("elsewhere")));

    await().until(() -> !received.isEmpty() && !otherReceived.isEmpty());
    assertThat(received).containsExactly(List.of("go"));
    assertThat(otherReceived).containsExactly(List.of("elsewhere"));
  }

  @Test
  void heldBroadcastsReachALateSubscriberInOrderAndAsTheyWereWhenSent() {
    broadcast(server, "before the hold");
    server.holdBroadcasts(CHANNEL, client.getLocalNode());
    final ArrayList<String> lines = lines("first");
    server.sendChannelMessage(CHANNEL, new LinesMessage(lines));
    lines.set(0, "second");
    server.sendChannelMessage(CHANNEL, new LinesMessage(lines));
    lines.set(0, "changed after sending");

    final List<List<String>> received = subscribe(client);
    await().until(() -> received.size() >= 2);
    broadcast(server, "live");
    await().until(() -> received.size() >= 3);

    assertThat(received).containsExactly(List.of("first"), List.of("second"), List.of("live"));
  }

  @Test
  void discardedBroadcastsAreNotSent() {
    server.holdBroadcasts(CHANNEL, client.getLocalNode());
    broadcast(server, "held");
    server.discardHeldBroadcasts(CHANNEL, client.getLocalNode());

    final List<List<String>> received = subscribe(client);
    await()
        .until(
            () -> {
              broadcast(server, "live");
              return !received.isEmpty();
            });

    assertThat(received).containsOnly(List.of("live"));
  }

  static String ask(final Messengers messengers, final String text) {
    return messengers.invokeRemoteMessage(REMOTE, new TextRequest(text), TextResponse.TYPE).text;
  }

  String askClient(final Messengers asked, final String text) {
    return server.invokeRemoteMessage(
            asked.getLocalNode(), REMOTE, new TextRequest(text), TextResponse.TYPE)
        .text;
  }

  void awaitHostKnowsRemote() {
    awaitKnown(client);
  }

  /** A client's registration takes a moment to reach the host. */
  void awaitKnown(final Messengers clientWithRemote) {
    await().ignoreExceptions().until(() -> askClient(clientWithRemote, "known?") != null);
  }

  /** Returns the live list of what the node receives. */
  static List<List<String>> subscribe(final Messengers messengers) {
    final List<List<String>> received = new CopyOnWriteArrayList<>();
    messengers.registerChannelSubscriber((TestChannel) received::add, CHANNEL);
    return received;
  }

  static void broadcast(final Messengers messengers, final String line) {
    messengers.sendChannelMessage(CHANNEL, new LinesMessage(lines(line)));
  }

  static ArrayList<String> lines(final String line) {
    return new ArrayList<>(List.of(line));
  }

  static void awaitQuietly(final CountDownLatch latch) {
    try {
      latch.await(20, TimeUnit.SECONDS);
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  interface TestRemote extends IRemote {
    @RemoteActionCode(0)
    String answer(String text);
  }

  interface TestChannel extends IChannelSubscriber {
    @RemoteActionCode(0)
    void receive(List<String> lines);
  }

  @AllArgsConstructor
  static final class TextRequest implements GameMessage {
    static final GameMessageType<TextRequest> TYPE =
        GameMessageType.of("test.textRequest", SenderRule.ANYONE, TextRequest.class);
    final String text;
  }

  static final class EngineRequest implements GameMessage {
    static final GameMessageType<EngineRequest> TYPE =
        GameMessageType.of("test.engineRequest", SenderRule.ENGINE, EngineRequest.class);
    final String text = "from the engine";
  }

  static final class EngineMessage implements GameMessage {
    static final GameMessageType<EngineMessage> TYPE =
        GameMessageType.of("test.engineMessage", SenderRule.ENGINE, EngineMessage.class);
  }

  @AllArgsConstructor
  static final class TextResponse implements GameMessage {
    static final GameMessageType<TextResponse> TYPE =
        GameMessageType.of("test.textResponse", SenderRule.REPLY, TextResponse.class);
    final String text;
  }

  @AllArgsConstructor
  static final class LinesMessage implements GameMessage {
    static final GameMessageType<LinesMessage> TYPE =
        GameMessageType.of("test.lines", SenderRule.ANYONE, LinesMessage.class);
    final ArrayList<String> lines;
  }
}
