package games.strategy.engine.framework;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.google.common.base.Strings;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.Resource;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.engine.framework.startup.launcher.LaunchAction;
import games.strategy.engine.player.Player;
import games.strategy.engine.random.IRandomStats;
import games.strategy.engine.random.RandomStatsDetails;
import games.strategy.net.ClientMessenger;
import games.strategy.net.INode;
import games.strategy.net.Messengers;
import games.strategy.net.ServerMessenger;
import games.strategy.triplea.Constants;
import games.strategy.triplea.delegate.EditDelegate;
import games.strategy.triplea.delegate.PurchaseDelegate;
import games.strategy.triplea.delegate.remote.IEditDelegate;
import games.strategy.triplea.delegate.remote.IPurchaseDelegate;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.triplea.domain.data.SystemId;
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
      return player;
    }

    @AfterEach
    void disconnect() {
      clientMessenger.shutDown();
      hostMessenger.shutDown();
    }

    /** While the test holds the lock, no purchase gets further than to change the game. */
    @Test
    void purchasesAtTheSameTimeAreCarriedOutOneAfterAnother() {
      final IDelegate purchase = gameData.getDelegate("purchase");
      final GamePlayer russians = gameData.getPlayerList().getPlayerId("Russians");
      final ProductionRule infantry =
          gameData.getProductionRuleList().getProductionRule("buyInfantry");
      final Resource pus = gameData.getResourceList().getResourceOrThrow(Constants.PUS);
      final int affordable =
          russians.getResources().getQuantity(pus) / infantry.getCosts().getInt(pus);
      final IntegerMap<ProductionRule> allMoney = new IntegerMap<>(Map.of(infantry, affordable));
      final int unitsBefore = russians.getUnitCollection().size();
      final List<String> errors = new CopyOnWriteArrayList<>();
      play =
          step -> {
            if (step.getDelegate().equals(purchase)) {
              final List<CompletableFuture<Void>> purchases;
              try (GameData.Unlocker ignored = gameData.acquireWriteLock()) {
                purchases =
                    Stream.generate(
                            () -> callInBackground(() -> errors.add(buy(purchase, allMoney))))
                        .limit(8)
                        .toList();
                Interruptibles.sleep(500);
              }
              purchases.forEach(CompletableFuture::join);
            }
          };

      runStepOf(purchase);

      assertThat(russians.getUnitCollection()).hasSize(unitsBefore + affordable);
      assertThat(errors).filteredOn(String::isEmpty).as("purchases that worked").hasSize(1);
    }

    private String buy(final IDelegate purchase, final IntegerMap<ProductionRule> units) {
      final var remote = (IPurchaseDelegate) client.getRemote(ServerGame.getRemoteName(purchase));
      return Strings.nullToEmpty(remote.purchase(units));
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

              final var edit =
                  (IEditDelegate)
                      client.getRemote(ServerGame.getRemoteName(gameData.getDelegate("edit")));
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

    /** The host answers calls in order, so it knows by then what the client registered. */
    private RandomStatsDetails getRandomStats() {
      return ((IRandomStats) client.getRemote(IRandomStats.RANDOM_STATS_REMOTE_NAME))
          .getRandomStats(6);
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
