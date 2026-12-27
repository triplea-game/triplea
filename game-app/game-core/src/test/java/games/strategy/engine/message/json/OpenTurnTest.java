package games.strategy.engine.message.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.RemoteName;
import games.strategy.net.INode;
import games.strategy.net.Node;
import java.net.InetAddress;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(30)
class OpenTurnTest {
  private final INode player = new Node("player", InetAddress.getLoopbackAddress(), 1);
  private final INode observer = new Node("observer", InetAddress.getLoopbackAddress(), 2);
  private final OpenTurn turn =
      new OpenTurn(
          player,
          List.of(new RemoteName("move", IRemote.class), new RemoteName("edit", IRemote.class)));

  @Test
  void playerOnTurnMayCallEachDelegateOfTheStep() {
    assertThat(turn.startCall(player, "move")).isTrue();
    assertThat(turn.startCall(player, "edit")).isTrue();
  }

  @Test
  void playerOnTurnMayNotCallADelegateOfAnotherStep() {
    assertThat(turn.startCall(player, "place")).isFalse();
  }

  @Test
  void othersMayNotCallTheDelegatesOfTheStep() {
    assertThat(turn.startCall(observer, "move")).isFalse();
  }

  @Test
  void playerMayNotCallTheDelegatesOnceDone() {
    turn.close();

    assertThat(turn.startCall(player, "move")).isFalse();
  }

  @Test
  void nobodyMayCallADelegateBeforeTheFirstTurn() {
    assertThat(OpenTurn.NONE.startCall(player, "move")).isFalse();
  }

  @Test
  void waitsForACallThatIsStillRunningWhenThePlayerIsDone() {
    turn.startCall(player, "move");
    turn.close();
    final CompletableFuture<Void> stepEnds =
        CompletableFuture.runAsync(() -> turn.awaitRunningCalls(() -> false));

    await()
        .during(Duration.ofMillis(300))
        .untilAsserted(() -> assertThat(stepEnds).isNotCompleted());
    turn.endCall();

    await().untilAsserted(() -> assertThat(stepEnds).isCompleted());
  }

  @Test
  void refusedCallIsNotWaitedFor() {
    turn.startCall(observer, "move");

    turn.awaitRunningCalls(() -> false);
  }

  @Test
  void stopsWaitingWhenTheGameIsOver() {
    turn.startCall(player, "move");
    final AtomicBoolean gameOver = new AtomicBoolean(false);
    final CompletableFuture<Void> stepEnds =
        CompletableFuture.runAsync(() -> turn.awaitRunningCalls(gameOver::get));

    gameOver.set(true);

    await().untilAsserted(() -> assertThat(stepEnds).isCompleted());
  }
}
