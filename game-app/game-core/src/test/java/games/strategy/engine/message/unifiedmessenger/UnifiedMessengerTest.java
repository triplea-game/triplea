package games.strategy.engine.message.unifiedmessenger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import games.strategy.engine.message.HubInvocationResults;
import games.strategy.engine.message.IChannelSubscriber;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.RemoteMethodCall;
import games.strategy.engine.message.RemoteMethodCallResults;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.SpokeInvoke;
import games.strategy.net.IMessenger;
import games.strategy.net.INode;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class UnifiedMessengerTest {
  private final INode client = mock(INode.class);
  private final INode host = mock(INode.class);
  private final IMessenger messenger = mock(IMessenger.class);

  interface ITextChannel extends IChannelSubscriber {
    @RemoteActionCode(0)
    void receive(String text);
  }

  /** Public, because calls look for the method on its class. */
  public static class TextSubscriber implements ITextChannel {
    private final CompletableFuture<String> received = new CompletableFuture<>();

    @Override
    public void receive(final String text) {
      received.complete(text);
    }
  }

  /**
   * The host holds calls for an observer who is joining, and sends them as soon as the observer has
   * announced its subscriber. Here they arrive before the announcement has even returned.
   */
  @Test
  void subscriberGetsCallsThatArriveWhileItIsBeingAnnounced() throws Exception {
    when(messenger.getLocalNode()).thenReturn(client);
    when(messenger.getServerNode()).thenReturn(host);
    final var unifiedMessenger = new UnifiedMessenger(messenger);
    final var call = callToReceive("held");
    final var callHandled = new CompletableFuture<RemoteMethodCallResults>();
    doAnswer(
            invocation -> {
              if (invocation.getArgument(0) instanceof HubInvocationResults results) {
                callHandled.complete(results.results);
              } else {
                unifiedMessenger.messageReceived(
                    new SpokeInvoke(UUID.randomUUID(), true, call, host), host);
                callHandled.get(10, TimeUnit.SECONDS);
              }
              return null;
            })
        .when(messenger)
        .send(any(), any());
    final var subscriber = new TextSubscriber();

    unifiedMessenger.addImplementor(
        new RemoteName("channel", ITextChannel.class), subscriber, true);

    assertThat(subscriber.received).isCompletedWithValue("held");
  }

  /** A warning is a window on the player's screen, which only the host may open. */
  @Test
  void failureToHandleABroadcastIsAWarningOnlyIfTheHostSentIt() throws Exception {
    final INode otherClient = mock(INode.class);
    when(messenger.getLocalNode()).thenReturn(client);
    when(messenger.getServerNode()).thenReturn(host);
    final var unifiedMessenger = new UnifiedMessenger(messenger);
    unifiedMessenger.addImplementor(
        new RemoteName("channel", ITextChannel.class), new FailingSubscriber(), true);
    final var logged = new CopyOnWriteArrayList<ILoggingEvent>();
    final var appender =
        new AppenderBase<ILoggingEvent>() {
          @Override
          protected void append(final ILoggingEvent event) {
            logged.add(event);
          }
        };
    appender.start();
    final Logger logger = (Logger) LoggerFactory.getLogger(UnifiedMessenger.class);
    logger.setLevel(Level.INFO);
    logger.addAppender(appender);
    try {
      for (final INode sender : List.of(otherClient, host)) {
        unifiedMessenger.messageReceived(
            new SpokeInvoke(null, false, callToReceive("go"), sender), host);
      }
      await().until(() -> logged.size() == 2);
    } finally {
      logger.detachAppender(appender);
      logger.setLevel(null);
    }

    assertThat(logged).extracting(ILoggingEvent::getLevel).containsExactly(Level.INFO, Level.WARN);
  }

  /** Public, because calls look for the method on its class. */
  public static class FailingSubscriber implements ITextChannel {
    @Override
    public void receive(final String text) {
      throw new IllegalStateException("cannot take " + text);
    }
  }

  private static RemoteMethodCall callToReceive(final String text) throws Exception {
    return new RemoteMethodCall(
        "channel", ITextChannel.class.getMethod("receive", String.class), new Object[] {text});
  }
}
