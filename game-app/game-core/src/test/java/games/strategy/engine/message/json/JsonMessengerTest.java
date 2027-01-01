package games.strategy.engine.message.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.chat.IChatChannel;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.unifiedmessenger.TypedMessageRegistry;
import games.strategy.engine.message.wire.NodeData;
import games.strategy.engine.message.wire.VoidAck;
import games.strategy.net.IMessenger;
import games.strategy.net.INode;
import games.strategy.net.Node;
import java.net.InetAddress;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class JsonMessengerTest {
  private static final RemoteName CHANNEL = new RemoteName("channel", IChatChannel.class);

  /**
   * The host holds messages for an observer who is joining, and sends them as soon as the observer
   * has announced its subscriber. Here one arrives before the announcement has even returned.
   */
  @Test
  void subscriberGetsMessagesThatArriveWhileItIsBeingAnnounced() throws Exception {
    final INode host = new Node("host", InetAddress.getLoopbackAddress(), 1);
    final IMessenger messenger = mock(IMessenger.class);
    when(messenger.getLocalNode())
        .thenReturn(new Node("client", InetAddress.getLoopbackAddress(), 2));
    when(messenger.getServerNode()).thenReturn(host);
    final var registry = new TypedMessageRegistry();
    final var jsonMessenger = new JsonMessenger(messenger, registry);
    final var received = new CompletableFuture<String>();
    registry.register(
        IChatChannel.PingMessage.TYPE,
        (message, implementor) -> {
          received.complete("ping");
          return new VoidAck();
        });
    final var held =
        new SpokeInvoke(
            UUID.randomUUID(),
            CHANNEL.getName(),
            new IChatChannel.PingMessage().toEnvelope(),
            NodeData.of(host));
    final var answered = new CompletableFuture<HubInvocationResults>();
    doAnswer(
            invocation -> {
              switch (invocation.getArgument(0)) {
                case HasEndPointImplementor ignored -> {
                  jsonMessenger.messageReceived(held, host);
                  answered.get(10, TimeUnit.SECONDS);
                }
                case HubInvocationResults results -> answered.complete(results);
                default -> throw new AssertionError("Unexpected message");
              }
              return null;
            })
        .when(messenger)
        .send(any(), any());

    jsonMessenger.registerChannelSubscriber(mock(IChatChannel.class), CHANNEL);

    assertThat(received).isCompletedWithValue("ping");
  }
}
