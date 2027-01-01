package games.strategy.engine.message.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import games.strategy.engine.message.wire.VoidAck;
import games.strategy.net.INode;
import games.strategy.net.LocalNoOpMessenger;
import games.strategy.net.Node;
import java.net.InetAddress;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** An exception in the hub is an error window for the host, or ends the connection. */
class JsonMessengerHubTest {
  private final INode client = new Node("client", InetAddress.getLoopbackAddress(), 1);
  private final INode host = new Node("host", InetAddress.getLoopbackAddress(), 2);
  private final JsonMessengerHub hub = new JsonMessengerHub(new LocalNoOpMessenger(), null);

  @Test
  void dropsAReplyThatNobodyAskedFor() {
    final HubInvocationResults reply =
        HubInvocationResults.of(UUID.randomUUID(), new TypedInvocationResult(new VoidAck()));

    assertThatCode(() -> hub.messageReceived(reply, client)).doesNotThrowAnyException();
  }

  @Test
  void nodeCanAddAndRemoveAnEndPointTwice() {
    hub.messageReceived(new HasEndPointImplementor("remote"), client);
    assertThatCode(() -> hub.messageReceived(new HasEndPointImplementor("remote"), client))
        .doesNotThrowAnyException();
    assertThat(hub.hasReceiversOtherThan(host, "remote")).isTrue();

    hub.messageReceived(new NoLongerHasEndPointImplementor("remote"), client);
    assertThat(hub.hasReceiversOtherThan(host, "remote")).isFalse();
    assertThatCode(() -> hub.messageReceived(new NoLongerHasEndPointImplementor("remote"), client))
        .doesNotThrowAnyException();
  }
}
