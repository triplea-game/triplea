package games.strategy.engine.framework;

import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.history.HistoryNode;
import games.strategy.net.INode;
import games.strategy.net.Messengers;
import games.strategy.triplea.delegate.PurchaseDelegate;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.triplea.io.IoUtils;
import org.triplea.java.Interruptibles;
import org.triplea.java.collections.IntegerMap;

class ClientGameTest extends AbstractClientSettingTestCase {
  @Test
  void followsTheHostToAStepWithoutAPlayer() {
    final Messengers messengers = mock(Messengers.class);
    when(messengers.getLocalNode()).thenReturn(mock(INode.class));
    final GameData gameData = TestMapGameData.MINIMAP.getGameData();
    final GamePlayer italians = gameData.getPlayerList().getPlayerId("Italians");
    new ClientGame(gameData, Set.of(), Map.of(), messengers);
    final var channel = ArgumentCaptor.forClass(IGameModifiedChannel.class);
    verify(messengers)
        .registerChannelSubscriber(channel.capture(), eq(IGame.GAME_MODIFICATION_CHANNEL));

    channel.getValue().stepChanged("gameInitDelegate", "initDelegate", null, 1, "", false);
    channel.getValue().stepChanged("italianEndTurn", "endTurn", italians, 1, "", false);
    channel.getValue().stepChanged("endRoundStep", "endRound", null, 1, "", false);

    assertThat(gameData.getSequence().getStep().getName()).isEqualTo("endRoundStep");
    assertThat(roundOfLastStep(gameData)).isEqualTo("Round: 1");

    channel.getValue().stepChanged("gameInitDelegate", "initDelegate", null, 2, "", false);

    assertThat(roundOfLastStep(gameData)).isEqualTo("Round: 2");
  }

  private static String roundOfLastStep(final GameData gameData) {
    return ((HistoryNode) gameData.getHistory().getLastNode().getParent()).getTitle();
  }

  private static PurchaseDelegate purchaseDelegate(final GameData data) {
    return (PurchaseDelegate) data.getDelegate("purchase");
  }

  @Test
  void shouldDropPurchaseRestoredFromSaveGameWhenItsStepEnds() throws Exception {
    final GameData hostData = TestMapGameData.WW2V3_1941.getGameData();
    hostData.getSequence().setRoundAndStep(1, "Purchase Units", germans(hostData));
    final ProductionRule buyInfantry =
        hostData.getProductionRuleList().getProductionRule("buyInfantry");
    final IntegerMap<ProductionRule> germanPurchase = IntegerMap.of(Map.of(buyInfantry, 10));
    purchaseDelegate(hostData).setPendingProductionRules(germanPurchase);
    final GameData clientData =
        IoUtils.readFromMemory(hostData.toBytes(), GameDataManager::loadGame).orElseThrow();
    final Messengers messengers = mock(Messengers.class);
    when(messengers.getLocalNode()).thenReturn(mock(INode.class));
    final ClientGame clientGame = new ClientGame(clientData, Set.of(), Map.of(), messengers);

    clientGame.gameModifiedChannel.stepChanged(
        "germanPurchase", "purchase", germans(clientData), 1, "Purchase Units", true);
    assertThat(purchaseDelegate(clientData).getPendingProductionRules())
        .as("the Germans can still resume their purchase")
        .isEqualTo(germanPurchase);

    clientGame.gameModifiedChannel.stepChanged(
        "russianPurchase", "purchase", russians(clientData), 1, "Purchase Units", false);
    assertThat(purchaseDelegate(clientData).getPendingProductionRules())
        .as("the Russians must not be offered the purchase of the Germans")
        .isNull();
  }

  @Test
  void nextHostIsWhoeverIsLeftWithTheFirstCountryOnTheMap() {
    final Messengers messengers = mock(Messengers.class);
    when(messengers.getLocalNode()).thenReturn(mock(INode.class));
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    final INode host = mock(INode.class);
    final INode ann = mock(INode.class);
    final INode bob = mock(INode.class);
    final INode observer = mock(INode.class);
    final List<String> countries =
        gameData.getPlayerList().getPlayers().stream().map(GamePlayer::getName).toList();
    final Map<String, INode> players =
        Map.of(countries.get(0), host, countries.get(1), bob, countries.get(2), ann);
    final ClientGame game = new ClientGame(gameData, Set.of(), players, messengers);

    assertThat(game.findNextHost(Set.of(observer, ann, bob))).contains(bob);
    assertThat(game.findNextHost(Set.of(observer, ann))).contains(ann);
    assertThat(game.findNextHost(Set.of(observer))).isEmpty();
  }

  /** The host refuses a second request while it answers the first. */
  @Test
  void asksForOneSaveAtATime(@TempDir final Path folder) {
    final Messengers messengers = mock(Messengers.class);
    when(messengers.getLocalNode()).thenReturn(mock(INode.class));
    final AtomicInteger requests = new AtomicInteger();
    final AtomicInteger mostRequests = new AtomicInteger();
    final IServerRemote host =
        () -> {
          mostRequests.accumulateAndGet(requests.incrementAndGet(), Math::max);
          Interruptibles.sleep(200);
          requests.decrementAndGet();
          return new byte[] {1, 2, 3};
        };
    when(messengers.invokeRemoteMessage(any(), isA(IServerRemote.GetSavedGameRequest.class), any()))
        .thenAnswer(invocation -> new IServerRemote.GetSavedGameResponse(host.getSavedGame()));
    final var game =
        new ClientGame(TestMapGameData.MINIMAP.getGameData(), Set.of(), Map.of(), messengers);

    final var saveFromMenu = saveInBackground(game, folder.resolve("menu"));
    final var saveForForum = saveInBackground(game, folder.resolve("forum"));

    assertThat(saveFromMenu).succeedsWithin(Duration.ofSeconds(30));
    assertThat(saveForForum).succeedsWithin(Duration.ofSeconds(30));
    assertThat(mostRequests).hasValue(1);
    assertThat(folder.resolve("menu")).hasBinaryContent(new byte[] {1, 2, 3});
    assertThat(folder.resolve("forum")).hasBinaryContent(new byte[] {1, 2, 3});
  }

  private static CompletableFuture<Void> saveInBackground(final IGame game, final Path file) {
    final CompletableFuture<Void> save = new CompletableFuture<>();
    Thread.startVirtualThread(
        () -> {
          try {
            game.saveGame(file);
            save.complete(null);
          } catch (final IOException e) {
            save.completeExceptionally(e);
          }
        });
    return save;
  }
}
