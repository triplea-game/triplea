package games.strategy.engine.message;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import games.strategy.net.INode;
import games.strategy.net.Node;
import java.net.InetAddress;
import org.junit.jupiter.api.Test;

class OneRequestAtATimeTest {
  private final INode client1 = new Node("client1", InetAddress.getLoopbackAddress(), 3301);
  private final INode client2 = new Node("client2", InetAddress.getLoopbackAddress(), 3302);
  private final OneRequestAtATime requests = new OneRequestAtATime();

  @Test
  void refusesSecondRequestDuringTheFirst() {
    final String answer =
        requests.answer(
            client1,
            () -> {
              assertThatThrownBy(() -> requests.answer(client1, () -> "second"))
                  .hasMessage("Still answering the previous request of client1");
              return "first";
            });

    assertThat(answer).isEqualTo("first");
  }

  @Test
  void answersAnotherNodeMeanwhile() {
    final String answer =
        requests.answer(client1, () -> requests.answer(client2, () -> "for client2"));

    assertThat(answer).isEqualTo("for client2");
  }

  @Test
  void answersTheNextRequestAfterOneThatFailed() {
    assertThatThrownBy(
            () ->
                requests.answer(
                    client1,
                    () -> {
                      throw new IllegalStateException("Can't save");
                    }))
        .hasMessage("Can't save");

    assertThat(requests.answer(client1, () -> "next")).isEqualTo("next");
  }
}
