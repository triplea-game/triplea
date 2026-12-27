package games.strategy.engine.framework;

import static games.strategy.triplea.Constants.EDIT_MODE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.google.common.base.Strings;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.startup.launcher.LaunchAction;
import games.strategy.engine.history.HistoryNode;
import games.strategy.engine.history.Step;
import games.strategy.engine.message.ConnectionLostException;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.RemoteNotFoundException;
import games.strategy.engine.player.Player;
import games.strategy.engine.player.PlayerQuestions;
import games.strategy.engine.random.IRandomStats;
import games.strategy.engine.random.RandomStatsDetails;
import games.strategy.net.ClientMessenger;
import games.strategy.net.INode;
import games.strategy.net.LocalNoOpMessenger;
import games.strategy.net.Messengers;
import games.strategy.net.ServerMessenger;
import games.strategy.triplea.ai.weak.WeakAi;
import games.strategy.triplea.delegate.EditDelegate;
import games.strategy.triplea.delegate.PurchaseDelegate;
import games.strategy.triplea.delegate.remote.DelegateMessages;
import games.strategy.triplea.delegate.remote.IEditDelegate;
import games.strategy.triplea.delegate.remote.IPurchaseDelegate;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.triplea.domain.data.SystemId;
import org.triplea.io.IoUtils;
import org.triplea.java.Interruptibles;
import org.triplea.java.collections.IntegerMap;

@Timeout(60)
class ServerGameTurnTest extends AbstractClientSettingTestCase {
  private final GameData gameData = TestMapGameData.MINIMAP.getGameData();

  /** A client plays every country. It is asked to play each step, and says when it is done. */
  @Nested
  class PlayerOnAnotherNode {
    private ServerMessenger hostMessenger;
    private ClientMessenger clientMessenger;
    private Messengers client;
    private ServerGame game;

    /** What the client does when it is asked to play a step. */
    private Consumer<GameStep> play = step -> {};

    /** How its players answer when they are asked to confirm something. */
    private BooleanSupplier confirm = () -> true;

    @BeforeEach
    void startGame() throws Exception {
      final EditDelegate edit = new EditDelegate();
      edit.initialize("edit", "edit");
      gameData.addDelegate(edit);
      hostMessenger = new ServerMessenger("host", 0, new GameObjectStreamFactory(gameData));
      hostMessenger.setAcceptNewConnections(true);
      final Messengers host = new Messengers(hostMessenger);
      clientMessenger =
          new ClientMessenger(
              "localhost",
              hostMessenger.getLocalNode().getPort(),
              "client",
              SystemId.of("client"),
              new GameObjectStreamFactory(gameData),
              null);
      client = new Messengers(clientMessenger);
      AbstractGame.registerMessageHandlers(client, gameData);
      final Map<String, INode> players = new HashMap<>();
      for (final GamePlayer player : gameData.getPlayerList()) {
        players.put(player.getName(), client.getLocalNode());
        client.registerRemote(remotePlayer(player), ServerGame.getRemoteName(player));
      }
      game = new ServerGame(gameData, Set.of(), players, host, mock(LaunchAction.class));
      game.setDelegateAutosavesEnabled(false);
      client.registerRemote(
          (IGameStepAdvancer) (stepName, player) -> play.accept(gameData.getSequence().getStep()),
          ClientGame.getRemoteStepAdvancerName(client.getLocalNode()));
      getRandomStats();
      game.setUpGameForRunningSteps();
    }

    private Player remotePlayer(final GamePlayer gamePlayer) {
      final Player player = mock(Player.class);
      when(player.getGamePlayer()).thenReturn(gamePlayer);
      when(player.confirmMoveKamikaze()).thenAnswer(invocation -> confirm.getAsBoolean());
      return player;
    }

    @AfterEach
    void disconnect() {
      clientMessenger.shutDown();
      hostMessenger.shutDown();
    }

    /** A call stays in the delegate for a while, so that calls which may overlap do. */
    @Test
    void callsToOneDelegateAreNeverInsideItAtTheSameTime() {
      final DelegateThatCountsCalls counting = new DelegateThatCountsCalls();
      counting.initialize("counting", "counting");
      gameData.addDelegate(counting);
      game.addDelegateMessenger(counting);

      Stream.generate(() -> callInBackground(() -> buy(counting, new IntegerMap<>())))
          .limit(4)
          .toList()
          .forEach(CompletableFuture::join);

      assertThat(counting.mostCallsInside).hasValue(1);
    }

    private String buy(final IDelegate purchase, final IntegerMap<ProductionRule> units) {
      final var remote = (IPurchaseDelegate) messagesTo(purchase);
      return Strings.nullToEmpty(remote.purchase(units));
    }

    private IRemote messagesTo(final IDelegate delegate) {
      return DelegateMessages.to(ServerGame.getRemoteName(delegate), client, gameData);
    }

    /** More calls wait for the first one than the host has threads for calls. */
    @Test
    void callThatWaitsForAnAnswerHoldsUpOnlyTheCallsToItsDelegate() {
      final CountDownLatch asked = new CountDownLatch(1);
      final CountDownLatch answer = new CountDownLatch(1);
      final IDelegate purchase = gameData.getDelegate("purchase");
      final IDelegate waiting = new DelegateThatWaits(asked, answer);
      waiting.initialize("waiting", "waiting");
      gameData.addDelegate(waiting);
      game.addDelegateMessenger(waiting);
      final List<String> replies = new CopyOnWriteArrayList<>();
      play =
          step -> {
            if (step.getDelegate().equals(purchase)) {
              final List<CompletableFuture<Void>> calls =
                  Stream.generate(
                          () ->
                              callInBackground(() -> replies.add(buy(waiting, new IntegerMap<>()))))
                      .limit(40)
                      .toList();
              Interruptibles.await(asked);

              final var edit = (IEditDelegate) messagesTo(gameData.getDelegate("edit"));
              assertThat(edit.addComment("hello")).isNull();
              assertThat(getRandomStats()).isNotNull();
              assertThat(replies).as("calls that wait").isEmpty();

              answer.countDown();
              calls.forEach(CompletableFuture::join);
            }
          };

      runStepOf(purchase);

      assertThat(replies).hasSize(40);
    }

    @Test
    void gameGoesOnWithTheDefaultWhenThePlayersProgramFailsToAnswer() {
      final AtomicInteger questions = new AtomicInteger();
      confirm =
          () -> {
            questions.incrementAndGet();
            throw new IllegalStateException("The client failed");
          };

      assertThat(askToConfirm()).isFalse();

      assertThat(questions).hasValue(2);
      assertThat(gameData.getHistory().getLastNode().getTitle())
          .contains("gave no possible answer about a move of air units that can't land");
    }

    @Test
    void questionFailsWhenTheConnectionToThePlayerIsLost() {
      confirm =
          () -> {
            clientMessenger.shutDown();
            return true;
          };

      assertThatThrownBy(this::askToConfirm).hasRootCauseInstanceOf(ConnectionLostException.class);
      assertThatThrownBy(this::askToConfirm).hasRootCauseInstanceOf(RemoteNotFoundException.class);
    }

    private boolean askToConfirm() {
      runStepOf(gameData.getDelegate("purchase"));
      final IDelegateBridge bridge = gameData.getDelegate("purchase").getBridge();
      return PlayerQuestions.askYesOrNo(
          bridge,
          bridge.getGamePlayer(),
          "a move of air units that can't land",
          Player::confirmMoveKamikaze);
    }

    /** The host answers calls in order, so it knows by then what the client registered. */
    private RandomStatsDetails getRandomStats() {
      return client
          .invokeRemoteMessage(
              IRandomStats.RANDOM_STATS_REMOTE_NAME,
              new IRandomStats.GetRandomStatsRequest(),
              IRandomStats.GetRandomStatsResponse.TYPE)
          .getRandomStats(gameData);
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
  }

  /** Every node learns of it, eg: a client that would host the game later. */
  @Test
  void editModeIsTurnedOffByAChangeWhenAnAiPlayersStepStarts() {
    final Messengers messengers = new Messengers(new LocalNoOpMessenger());
    final Set<Player> ais =
        gameData.getPlayerList().stream()
            .map(player -> new WeakAi(player.getName()))
            .collect(Collectors.toSet());
    final ServerGame game =
        new ServerGame(gameData, ais, Map.of(), messengers, mock(LaunchAction.class));
    game.setDelegateAutosavesEnabled(false);
    game.setUpGameForRunningSteps();
    gameData.getProperties().set(EDIT_MODE, true);
    final GameData gameOfAnotherNode =
        GameDataManager.loadGame(new ByteArrayInputStream(gameData.toBytes())).orElseThrow();
    final IGameModifiedChannel anotherNode = mock(IGameModifiedChannel.class);
    doAnswer(
            invocation -> {
              // What the AI player does in the step doesn't matter
              if (EditDelegate.getEditMode(gameOfAnotherNode.getProperties())) {
                gameOfAnotherNode.performChange(invocation.getArgument(0));
              }
              return null;
            })
        .when(anotherNode)
        .gameDataChanged(any());
    messengers.registerChannelSubscriber(anotherNode, IGame.GAME_MODIFICATION_CHANNEL);

    while (EditDelegate.getEditMode(gameData.getProperties())) {
      game.runNextStep();
    }

    assertThat(EditDelegate.getEditMode(gameOfAnotherNode.getProperties())).isFalse();
  }

  @Nested
  class SavedGame {
    /** Some autosaves are made at this point, eg: the one before a battle. */
    @Test
    void savedBetweenTwoStepsGetsTheNewStepInItsHistory() throws Exception {
      playUntil("russianBattle", step -> {});

      final GameData loaded = resume(save());

      assertThat(stepsInHistory(gameData)).last().isEqualTo("russianCombatMove");
      assertThat(stepsInHistory(loaded)).last().isEqualTo("russianBattle");
    }

    @Test
    void savedDuringAStepKeepsItsHistory() throws Exception {
      final Map<String, byte[]> saves = new HashMap<>();
      playUntil(
          "russianBattle",
          step -> {
            gameData.getHistory().getHistoryWriter().startEvent("a move");
            saves.put(step, save());
          });
      final byte[] save = saves.get("russianCombatMove");

      final GameData loaded = resume(save);

      assertThat(stepsInHistory(loaded))
          .isEqualTo(stepsInHistory(load(save)))
          .last()
          .isEqualTo("russianCombatMove");
    }

    private void playUntil(final String stepName, final Consumer<String> play) {
      final ServerGame game = newGame(gameData, play);
      game.setUpGameForRunningSteps();
      while (!gameData.getSequence().getStep().getName().equals(stepName)) {
        game.runNextStep();
      }
    }

    private byte[] save() {
      try {
        return IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, gameData));
      } catch (final IOException e) {
        throw new UncheckedIOException(e);
      }
    }

    private GameData resume(final byte[] save) throws IOException {
      final GameData loaded = load(save);
      newGame(loaded, step -> {}).setUpGameForRunningSteps();
      return loaded;
    }

    private GameData load(final byte[] save) throws IOException {
      return IoUtils.readFromMemory(save, GameDataManager::loadGame).orElseThrow();
    }

    private ServerGame newGame(final GameData data, final Consumer<String> play) {
      final Set<Player> players =
          data.getPlayerList().getPlayers().stream()
              .map(player -> localPlayer(player, play))
              .collect(Collectors.toSet());
      final ServerGame game =
          new ServerGame(
              data,
              players,
              new HashMap<>(),
              new Messengers(new LocalNoOpMessenger()),
              mock(LaunchAction.class));
      game.setDelegateAutosavesEnabled(false);
      return game;
    }

    private Player localPlayer(final GamePlayer gamePlayer, final Consumer<String> play) {
      final Player player = mock(Player.class);
      when(player.getGamePlayer()).thenReturn(gamePlayer);
      when(player.getName()).thenReturn(gamePlayer.getName());
      when(player.getPlayerLabel()).thenReturn("Test");
      doAnswer(
              call -> {
                play.accept(call.getArgument(0));
                return null;
              })
          .when(player)
          .start(anyString());
      return player;
    }

    private List<String> stepsInHistory(final GameData data) {
      return Collections.list(((HistoryNode) data.getHistory().getRoot()).preorderEnumeration())
          .stream()
          .filter(Step.class::isInstance)
          .map(node -> ((Step) node).getStepName())
          .toList();
    }
  }

  private static final class DelegateThatCountsCalls extends PurchaseDelegate {
    private final AtomicInteger callsInside = new AtomicInteger();
    private final AtomicInteger mostCallsInside = new AtomicInteger();

    @Override
    public String purchase(final IntegerMap<ProductionRule> productionRules) {
      mostCallsInside.accumulateAndGet(callsInside.incrementAndGet(), Math::max);
      Interruptibles.sleep(200);
      callsInside.decrementAndGet();
      return "";
    }
  }

  /** Stands for a delegate that asks a player while it handles a call. */
  private static final class DelegateThatWaits extends PurchaseDelegate {
    private final CountDownLatch asked;
    private final CountDownLatch answer;

    DelegateThatWaits(final CountDownLatch asked, final CountDownLatch answer) {
      this.asked = asked;
      this.answer = answer;
    }

    @Override
    public String purchase(final IntegerMap<ProductionRule> productionRules) {
      asked.countDown();
      Interruptibles.await(answer);
      return "";
    }
  }
}
