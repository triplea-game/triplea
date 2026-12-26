package games.strategy.engine.framework.startup.launcher;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.message.MessageContext;
import games.strategy.net.INode;
import games.strategy.net.Node;
import java.net.InetAddress;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class ServerReadyTest {
  private final INode client1 = new Node("client1", InetAddress.getLoopbackAddress(), 3301);
  private final INode client2 = new Node("client2", InetAddress.getLoopbackAddress(), 3302);

  @Test
  void waitsForEachClient() {
    final var serverReady = new ServerLauncher.ServerReady(Set.of(client1, client2));

    sayReady(serverReady, client1);
    sayReady(serverReady, client2);

    assertThat(awaitInBackground(serverReady)).succeedsWithin(Duration.ofSeconds(5));
  }

  @Test
  void clientThatIsReadyTwiceCountsOnce() {
    final var serverReady = new ServerLauncher.ServerReady(Set.of(client1, client2));

    sayReady(serverReady, client1);
    sayReady(serverReady, client1);

    assertThat(awaitInBackground(serverReady)).failsWithin(Duration.ofMillis(500));
    sayReady(serverReady, client2);
  }

  @Test
  void clientThatConnectsLaterIsNotReadyInPlaceOfAnother() {
    final INode newcomer = new Node("newcomer", InetAddress.getLoopbackAddress(), 3303);
    final var serverReady = new ServerLauncher.ServerReady(Set.of(client1, client2));

    sayReady(serverReady, client1);
    sayReady(serverReady, newcomer);

    assertThat(awaitInBackground(serverReady)).failsWithin(Duration.ofMillis(500));
    sayReady(serverReady, client2);
  }

  private static void sayReady(final ServerLauncher.ServerReady serverReady, final INode client) {
    MessageContext.setSenderNodeForThread(client);
    try {
      serverReady.clientReady();
    } finally {
      MessageContext.setSenderNodeForThread(null);
    }
  }

  private static CompletableFuture<Void> awaitInBackground(
      final ServerLauncher.ServerReady serverReady) {
    return CompletableFuture.runAsync(
        () -> serverReady.await(20, TimeUnit.SECONDS), Thread::startVirtualThread);
  }
}
