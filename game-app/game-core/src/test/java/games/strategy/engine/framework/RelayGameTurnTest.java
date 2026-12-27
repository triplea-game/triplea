package games.strategy.engine.framework;

import static games.strategy.triplea.Constants.EDIT_MODE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.startup.launcher.LaunchAction;
import games.strategy.engine.message.ConnectionLostException;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.RemoteNotFoundException;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.json.MessageRefusedException;
import games.strategy.engine.message.wire.BooleanResponse;
import games.strategy.engine.message.wire.ErrorResponse;
import games.strategy.engine.message.wire.VoidAck;
import games.strategy.engine.player.Player;
import games.strategy.engine.player.PlayerQuestions;
import games.strategy.engine.random.IRandomStats;
import games.strategy.net.INode;
import games.strategy.net.Messengers;
import games.strategy.net.websocket.transport.WebsocketClientMessenger;
import games.strategy.net.websocket.transport.WebsocketServerMessenger;
import games.strategy.triplea.delegate.EditDelegate;
import games.strategy.triplea.delegate.remote.IAbstractForumPosterDelegate.GetHasPostedTurnSummaryRequest;
import games.strategy.triplea.delegate.remote.IEditDelegate;
import games.strategy.triplea.delegate.remote.IPurchaseDelegate.PurchaseRequest;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.net.URI;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.triplea.game.server.GameRelayServer;
import org.triplea.java.Interruptibles;

/** A client in a relay game plays every country. The host checks what it sends, and when. */
@Timeout(60)
class RelayGameTurnTest extends AbstractClientSettingTestCase {
  private final GameData gameData = TestMapGameData.MINIMAP.getGameData();

  private final GameRelayServer relay = new GameRelayServer(0);
  private WebsocketServerMessenger hostMessenger;
  private WebsocketClientMessenger clientMessenger;
  private Messengers host;
  private Messengers client;
  private ServerGame game;

  /** What the client does when it is asked to play a step. */
  private Consumer<GameStep> play = step -> {};

  @BeforeEach
  void startGame() throws Exception {
    final EditDelegate edit = new EditDelegate();
    edit.initialize("edit", "edit");
    gameData.addDelegate(edit);
    relay.start();
    final URI uri = GameRelayServer.createLocalhostConnectionUri(relay.getPort());
    hostMessenger = new WebsocketServerMessenger(uri, "game", "host");
    clientMessenger = new WebsocketClientMessenger(uri, "game", "client");
    host = new Messengers(hostMessenger);
    client = new Messengers(clientMessenger);
    final Map<String, INode> players = new HashMap<>();
    for (final GamePlayer player : gameData.getPlayerList()) {
      players.put(player.getName(), client.getLocalNode());
    }
    game = new ServerGame(gameData, Set.of(), players, host, mock(LaunchAction.class));
    game.setDelegateAutosavesEnabled(false);
    client.registerMessageHandler(
        IGameStepAdvancer.StartPlayerStepRequest.TYPE,
        (request, implementor) -> {
          play.accept(gameData.getSequence().getStep());
          return new VoidAck();
        });
    client.registerRemote(
        (IGameStepAdvancer) (stepName, player) -> {},
        ClientGame.getRemoteStepAdvancerName(client.getLocalNode()));
    getRandomStats();
    game.setUpGameForRunningSteps();
  }

  @AfterEach
  void disconnect() {
    clientMessenger.shutDown();
    hostMessenger.shutDown();
    relay.stop();
  }

  @Test
  void mayCallTheDelegateOfTheStepAndTheEditDelegateDuringTheStepOnly() {
    final IDelegate purchase = gameData.getDelegate("purchase");
    final Map<String, Boolean> admittedDuringStep = new HashMap<>();
    play =
        step -> {
          if (step.getDelegate().equals(purchase)) {
            admittedDuringStep.put("purchase", isAdmitted(purchase));
            admittedDuringStep.put("another step", isAdmitted(gameData.getDelegate("endTurn")));
            admittedDuringStep.put("edit", isCommentAdmitted());
          }
        };
    assertThat(isAdmitted(purchase)).as("before the step").isFalse();

    runStepOf(purchase);

    assertThat(admittedDuringStep)
        .containsExactlyInAnyOrderEntriesOf(
            Map.of("purchase", true, "another step", false, "edit", true));
    assertThat(isAdmitted(purchase)).as("after the step").isFalse();
    assertThat(isCommentAdmitted()).as("comment after the step").isFalse();
  }

  @Test
  void stepEndsOnlyAfterTheCallsThatThePlayerMadeDuringIt() throws Exception {
    final CountDownLatch callIsRunning = new CountDownLatch(1);
    final CountDownLatch finishCall = new CountDownLatch(1);
    host.registerMessageHandler(
        GetHasPostedTurnSummaryRequest.TYPE,
        (request, implementor) -> {
          callIsRunning.countDown();
          awaitQuietly(finishCall);
          return new BooleanResponse(false);
        });
    final IDelegate purchase = gameData.getDelegate("purchase");
    play =
        step -> {
          if (step.getDelegate().equals(purchase)) {
            CompletableFuture.runAsync(() -> isAdmitted(purchase));
            awaitQuietly(callIsRunning);
          }
        };

    final CompletableFuture<Void> step = CompletableFuture.runAsync(() -> runStepOf(purchase));

    awaitQuietly(callIsRunning);
    await()
        .during(Duration.ofMillis(500))
        .untilAsserted(() -> assertThat(step).as("the call is still running").isNotDone());
    finishCall.countDown();
    step.get(20, TimeUnit.SECONDS);
  }

  /** A call stays in the delegate for a while, so that calls which may overlap do. */
  @Test
  void callsToOneDelegateAreNeverInsideItAtTheSameTime() {
    final AtomicInteger callsInside = new AtomicInteger();
    final AtomicInteger mostCallsInside = new AtomicInteger();
    host.registerMessageHandler(
        GetHasPostedTurnSummaryRequest.TYPE,
        (request, implementor) -> {
          mostCallsInside.accumulateAndGet(callsInside.incrementAndGet(), Math::max);
          Interruptibles.sleep(200);
          callsInside.decrementAndGet();
          return new BooleanResponse(false);
        });
    final IDelegate purchase = gameData.getDelegate("purchase");
    play =
        step -> {
          if (step.getDelegate().equals(purchase)) {
            Stream.generate(() -> callInBackground(() -> isAdmitted(purchase)))
                .limit(4)
                .toList()
                .forEach(CompletableFuture::join);
          }
        };

    runStepOf(purchase);

    assertThat(mostCallsInside).hasValue(1);
  }

  /** More calls wait for the first one than the host has threads for messages. */
  @Test
  void callThatWaitsForAnAnswerHoldsUpOnlyTheCallsToItsDelegate() {
    final CountDownLatch asked = new CountDownLatch(1);
    final CountDownLatch answer = new CountDownLatch(1);
    letDelegatesAskThePlayer(asked, answer);
    final IDelegate purchase = gameData.getDelegate("purchase");
    final List<Boolean> admitted = new CopyOnWriteArrayList<>();
    play =
        step -> {
          if (step.getDelegate().equals(purchase)) {
            final List<CompletableFuture<Void>> calls =
                Stream.generate(() -> callInBackground(() -> admitted.add(isAdmitted(purchase))))
                    .limit(40)
                    .toList();
            awaitQuietly(asked);

            assertThat(isCommentAdmitted()).isTrue();
            assertThat(getRandomStats()).isNotNull();
            assertThat(admitted).as("calls that wait").isEmpty();

            answer.countDown();
            calls.forEach(CompletableFuture::join);
          }
        };

    runStepOf(purchase);

    assertThat(admitted).hasSize(40).containsOnly(true);
  }

  @Test
  void stepEndsWhenTheGameIsOverAlthoughACallStillWaitsForAnAnswer() throws Exception {
    final CountDownLatch asked = new CountDownLatch(1);
    final CountDownLatch answer = new CountDownLatch(1);
    letDelegatesAskThePlayer(asked, answer);
    final IDelegate purchase = gameData.getDelegate("purchase");
    play =
        step -> {
          if (step.getDelegate().equals(purchase)) {
            callInBackground(() -> isAdmitted(purchase));
            awaitQuietly(asked);
          }
        };
    final CompletableFuture<Void> step = callInBackground(() -> runStepOf(purchase));
    awaitQuietly(asked);

    game.stopGame();

    step.get(10, TimeUnit.SECONDS);
    answer.countDown();
  }

  @Test
  void stepEndsAfterACallWithUnreadableContent() throws Exception {
    final IDelegate purchase = gameData.getDelegate("purchase");
    final List<String> failures = new CopyOnWriteArrayList<>();
    play =
        step -> {
          if (step.getDelegate().equals(purchase)) {
            try {
              client.invokeRemoteMessage(
                  ServerGame.getRemoteName(purchase), new MalformedPurchase(), ErrorResponse.TYPE);
            } catch (final RuntimeException e) {
              failures.add(e.getCause().getMessage());
            }
          }
        };

    callInBackground(() -> runStepOf(purchase)).get(20, TimeUnit.SECONDS);

    assertThat(failures).singleElement().asString().contains("Not the content of a message");
  }

  @Test
  void nobodyMayCallTheDelegateAfterAStepThatFailed() {
    final IDelegate purchase = gameData.getDelegate("purchase");
    play =
        step -> {
          if (step.getDelegate().equals(purchase)) {
            throw new IllegalStateException("The client failed");
          }
        };

    assertThatThrownBy(() -> runStepOf(purchase)).hasStackTraceContaining("The client failed");

    assertThat(isAdmitted(purchase)).isFalse();
  }

  @Test
  void editModeStaysOnInTheStepOfAPersonOnAnotherNode() {
    gameData.getProperties().set(EDIT_MODE, true);

    runStepOf(gameData.getDelegate("purchase"));

    assertThat(EditDelegate.getEditMode(gameData.getProperties())).isTrue();
  }

  @Test
  void gameGoesOnWithTheDefaultWhenThePlayersProgramFailsToAnswer() {
    final AtomicInteger questions = new AtomicInteger();
    letPlayersConfirm(
        () -> {
          questions.incrementAndGet();
          throw new IllegalStateException("The client failed");
        });

    assertThat(askToConfirm()).isFalse();

    assertThat(questions).hasValue(2);
    assertThat(gameData.getHistory().getLastNode().getTitle())
        .contains("gave no possible answer about a move of air units that can't land");
  }

  @Test
  void gameGoesOnWithTheDefaultWhenAConnectedPlayerIsNotThereToAnswer() {
    assertThat(askToConfirm()).isFalse();
  }

  @Test
  void questionFailsWhenTheConnectionToThePlayerIsLost() {
    letPlayersConfirm(
        () -> {
          clientMessenger.shutDown();
          return true;
        });

    assertThatThrownBy(this::askToConfirm).hasCauseInstanceOf(ConnectionLostException.class);
    assertThatThrownBy(this::askToConfirm).hasCauseInstanceOf(RemoteNotFoundException.class);
  }

  private boolean askToConfirm() {
    runStepOf(gameData.getDelegate("purchase"));
    final IDelegateBridge bridge = gameData.getDelegate("purchase").getBridge();
    return askToConfirm(bridge);
  }

  private static boolean askToConfirm(final IDelegateBridge bridge) {
    return PlayerQuestions.askYesOrNo(
        bridge,
        bridge.getGamePlayer(),
        "a move of air units that can't land",
        Player::confirmMoveKamikaze);
  }

  /** Asking whether the turn has been posted stands for any call that asks the player. */
  private void letDelegatesAskThePlayer(final CountDownLatch asked, final CountDownLatch answer) {
    letPlayersConfirm(
        () -> {
          asked.countDown();
          awaitQuietly(answer);
          return true;
        });
    host.registerMessageHandler(
        GetHasPostedTurnSummaryRequest.TYPE,
        (request, implementor) -> {
          final IDelegateBridge bridge = gameData.getSequence().getStep().getDelegate().getBridge();
          return new BooleanResponse(askToConfirm(bridge));
        });
  }

  private void letPlayersConfirm(final BooleanSupplier answer) {
    client.registerMessageHandler(
        Player.ConfirmMoveKamikazeRequest.TYPE,
        (request, implementor) -> new BooleanResponse(answer.getAsBoolean()));
    for (final GamePlayer player : gameData.getPlayerList()) {
      client.registerRemote(mock(Player.class), ServerGame.getRemoteName(player));
    }
    getRandomStats();
  }

  /** The host answers messages in order, so it knows by then what the client registered. */
  private IRandomStats.GetRandomStatsResponse getRandomStats() {
    return client.invokeRemoteMessage(
        IRandomStats.RANDOM_STATS_REMOTE_NAME,
        new IRandomStats.GetRandomStatsRequest(),
        IRandomStats.GetRandomStatsResponse.TYPE);
  }

  private static CompletableFuture<Void> callInBackground(final Runnable call) {
    return CompletableFuture.runAsync(call, Thread::startVirtualThread);
  }

  private void runStepOf(final IDelegate delegate) {
    while (!gameData.getSequence().getStep().getDelegate().equals(delegate)) {
      game.runNextStep();
    }
    game.runNextStep();
  }

  private boolean isAdmitted(final IDelegate delegate) {
    return isAdmitted(
        () ->
            client.invokeRemoteMessage(
                ServerGame.getRemoteName(delegate),
                new GetHasPostedTurnSummaryRequest(),
                BooleanResponse.TYPE));
  }

  private boolean isCommentAdmitted() {
    return isAdmitted(
        () ->
            client.invokeRemoteMessage(
                ServerGame.getRemoteName(gameData.getDelegate("edit")),
                new IEditDelegate.AddCommentRequest("hello"),
                ErrorResponse.TYPE));
  }

  private boolean isAdmitted(final Runnable call) {
    try {
      call.run();
      return true;
    } catch (final RuntimeException e) {
      assertThat(e).hasCauseInstanceOf(MessageRefusedException.class);
      return false;
    }
  }

  private void awaitQuietly(final CountDownLatch latch) {
    try {
      latch.await(20, TimeUnit.SECONDS);
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static final class MalformedPurchase implements GameMessage {
    static final GameMessageType<MalformedPurchase> TYPE =
        GameMessageType.of(
            PurchaseRequest.TYPE.getMessageTypeId(), SenderRule.ON_TURN, MalformedPurchase.class);
    final String productionRules = "a text rather than a map";
  }
}
