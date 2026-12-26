package games.strategy.engine.message.unifiedmessenger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.message.HubInvocationResults;
import games.strategy.engine.message.IChannelSubscriber;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.RemoteMethodCall;
import games.strategy.engine.message.RemoteMethodCallResults;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.SpokeInvoke;
import games.strategy.net.IMessenger;
import games.strategy.net.INode;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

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
    final var call =
        new RemoteMethodCall(
            "channel",
            ITextChannel.class.getMethod("receive", String.class),
            new Object[] {"held"});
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
}
