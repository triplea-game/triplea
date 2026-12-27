package games.strategy.engine.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import games.strategy.engine.framework.ClientGame;
import games.strategy.engine.framework.GameDataFileUtils;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameObjectStreamFactory;
import games.strategy.engine.framework.IGame;
import games.strategy.engine.framework.IGameModifiedChannel;
import games.strategy.engine.framework.ServerGame;
import games.strategy.engine.framework.startup.launcher.IServerReady;
import games.strategy.engine.framework.startup.ui.PlayerTypes;
import games.strategy.engine.history.HistoryNode;
import games.strategy.engine.history.Step;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.wire.VoidAck;
import games.strategy.engine.player.Player;
import games.strategy.net.ClientMessenger;
import games.strategy.net.Messengers;
import games.strategy.net.ServerMessenger;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import javax.swing.tree.TreeNode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.triplea.domain.data.SystemId;
import org.triplea.game.server.HeadlessGameServer;
import org.triplea.game.server.HeadlessLaunchAction;
import org.triplea.java.Interruptibles;

/**
 * Loses the host in the middle of a step of an all-AI game, saves the game on the client, and plays
 * on from that save. Only the host's delegates know what was done in the step, so these check that
 * the game goes on without that.
 */
@Timeout(value = 5, unit = TimeUnit.MINUTES)
class SaveAfterHostLostTest {
  @TempDir private Path saveFolder;

  @BeforeAll
  static void setUp() throws IOException {
    GameTestUtils.setUp();
  }

  @ParameterizedTest
  @CsvSource({
    "minimap.xml, russianPurchase, Russians buy",
    "minimap.xml, russianCombatMove, moved from",
    "minimap.xml, russianBattle, lost in",
    "ww2v2.xml, russianPlace, placed in"
  })
  void saveGoesOnFromTheStepInWhichTheHostWasLost(
      final String mapXml, final String stepName, final String event) throws Exception {
    final LostGame game = playUntilHostIsLost(mapXml, stepName, event);

    final GameData loaded = saveAndLoad(game.client);

    assertThat(loaded.getSequence().getRound()).isEqualTo(game.round);
    assertThat(loaded.getSequence().getStep().getName()).isEqualTo(stepName);
    assertThat(GameSaveTest.describeTerritories(loaded)).isEqualTo(game.hostTerritories);
    assertThat(GameSaveTest.describePlayers(loaded)).isEqualTo(game.hostPlayers);

    playUntilRound(game.round + 2, loaded);

    assertThat(loaded.getSequence().getRound()).isEqualTo(game.round + 2);
    assertThat(stepsOfRound(game.round, loaded))
        .extracting(Step::getStepName)
        .doesNotHaveDuplicates()
        .contains(stepName);
    // It is played in the first round only, unless the save lost count of that
    assertThat(stepsOfRound(1, loaded)).extracting(Step::getStepName).contains("gameInitDelegate");
    assertThat(stepsOfRound(game.round + 1, loaded))
        .extracting(Step::getStepName)
        .isNotEmpty()
        .doesNotContain("gameInitDelegate");
  }

  @Test
  void battleUnderWayIsFoughtAgain() throws Exception {
    final LostGame game = playUntilHostIsLost("minimap.xml", "russianBattle", "Battle in");

    final GameData loaded = saveAndLoad(game.client);
    final String battleUnderWay = battlesOfRussianTurn(game.round, loaded).getLast();
    playUntilRound(game.round + 1, loaded);

    assertThat(battlesOfRussianTurn(game.round, loaded))
        .filteredOn(battleUnderWay::equals)
        .hasSize(2);
  }

  private record LostGame(
      ClientGame client,
      int round,
      Map<String, String> hostTerritories,
      Map<String, String> hostPlayers) {}

  /**
   * The host plays all players, and the client watches. The connection breaks in the third round or
   * later, when the client has seen everything up to an event with the given text.
   */
  private static LostGame playUntilHostIsLost(
      final String mapXml, final String stepName, final String event) throws Exception {
    final GameData hostData = GameTestUtils.loadGameData(mapXml);
    final var hostMessenger = new ServerMessenger("host", 0, new GameObjectStreamFactory(hostData));
    hostMessenger.setAcceptNewConnections(true);
    final var hostMessengers = new Messengers(hostMessenger);
    final var clientStreams = new GameObjectStreamFactory(null);
    final var clientMessenger =
        new ClientMessenger(
            "localhost",
            hostMessenger.getLocalNode().getPort(),
            "client",
            SystemId.of("client"),
            clientStreams,
            null);
    final var clientMessengers = new Messengers(clientMessenger);
    final CountDownLatch connectionLost = new CountDownLatch(1);
    clientMessenger.addErrorListener(cause -> connectionLost.countDown());

    final GameData clientData =
        GameDataManager.loadGame(new ByteArrayInputStream(hostData.toBytes())).orElseThrow();
    clientStreams.setData(clientData);
    final ClientGame client = new ClientGame(clientData, Set.of(), Map.of(), clientMessengers);
    final AtomicInteger handledByClient = new AtomicInteger();
    clientMessengers.registerChannelSubscriber(
        new GameListener(handledByClient, text -> {}), IGame.GAME_MODIFICATION_CHANNEL);
    // The host handles the client's messages in order, so once it answers, it knows the listeners
    final var hostKnowsListeners = new RemoteName("host knows listeners", IServerReady.class);
    hostMessengers.registerRemote((IServerReady) () -> {}, hostKnowsListeners);
    IServerReady.registerHandlers(clientMessengers);
    clientMessengers.invokeRemoteMessage(
        hostKnowsListeners, new IServerReady.ClientReadyRequest(), VoidAck.TYPE);

    final var launchAction = new HeadlessLaunchAction(mock(HeadlessGameServer.class));
    final Set<Player> ais =
        hostData
            .getGameLoader()
            .newPlayers(
                hostData.getPlayerList().getPlayers().stream()
                    .collect(Collectors.toMap(GamePlayer::getName, p -> PlayerTypes.WEAK_AI)));
    final var host = new ServerGame(hostData, ais, Map.of(), hostMessengers, launchAction);
    host.setDelegateAutosavesEnabled(false);
    host.setStopGameOnDelegateExecutionStop(true);
    hostData.getGameLoader().startGame(host, ais, launchAction, null);
    final AtomicInteger sentByHost = new AtomicInteger();
    final var lostGame = new AtomicReference<LostGame>();
    hostMessengers.registerChannelSubscriber(
        new GameListener(
            sentByHost,
            text -> {
              if (lostGame.get() == null
                  && hostData.getSequence().getRound() >= 3
                  && hostData.getSequence().getStep().getName().equals(stepName)
                  && text.contains(event)) {
                boolean isWaiting = true;
                while (isWaiting && handledByClient.get() < sentByHost.get()) {
                  isWaiting = Interruptibles.sleep(5);
                }
                lostGame.set(
                    new LostGame(
                        client,
                        hostData.getSequence().getRound(),
                        GameSaveTest.describeTerritories(hostData),
                        GameSaveTest.describePlayers(hostData)));
                hostMessenger.removeConnection(clientMessenger.getLocalNode());
              }
            }),
        IGame.GAME_MODIFICATION_CHANNEL);

    host.setUpGameForRunningSteps();
    while (lostGame.get() == null && !host.isGameOver()) {
      host.runNextStep();
    }
    assertThat(connectionLost.await(1, TimeUnit.MINUTES)).isTrue();
    host.stopGame();
    hostMessengers.shutDown();
    return lostGame.get();
  }

  private GameData saveAndLoad(final IGame game) throws IOException {
    final Path saveFile = saveFolder.resolve("save" + GameDataFileUtils.getExtension());
    game.saveGame(saveFile);
    return GameDataManager.loadGame(saveFile).orElseThrow();
  }

  private static void playUntilRound(final int round, final GameData data) {
    final ServerGame game = GameTestUtils.setUpGameWithAis(data);
    game.setStopGameOnDelegateExecutionStop(true);
    game.setUpGameForRunningSteps();
    while (data.getSequence().getRound() < round && !game.isGameOver()) {
      game.runNextStep();
    }
    if (!game.isGameOver()) {
      game.stopGame();
    }
  }

  private static List<Step> stepsOfRound(final int round, final GameData data) {
    return children(children(data.getHistory().getRoot()).get(round - 1)).stream()
        .map(Step.class::cast)
        .toList();
  }

  private static List<String> battlesOfRussianTurn(final int round, final GameData data) {
    return stepsOfRound(round, data).stream()
        .filter(step -> step.getStepName().equals("russianBattle"))
        .flatMap(step -> children(step).stream())
        .map(HistoryNode::getTitle)
        .filter(title -> title.startsWith("Battle in"))
        .toList();
  }

  private static List<HistoryNode> children(final Object node) {
    return Collections.list(((TreeNode) node).children()).stream()
        .map(HistoryNode.class::cast)
        .toList();
  }

  /** Must subscribe after the game's own listener, which makes the changes. */
  private record GameListener(AtomicInteger handledMessages, Consumer<String> onEvent)
      implements IGameModifiedChannel {
    @Override
    public void gameDataChanged(final Change change) {
      handledMessages.incrementAndGet();
    }

    @Override
    public void startHistoryEvent(final String event, final @Nullable Object renderingData) {
      startHistoryEvent(event);
    }

    @Override
    public void startHistoryEvent(final String event) {
      handledMessages.incrementAndGet();
      onEvent.accept(event);
    }

    @Override
    public void addChildToEvent(final String text, final Object renderingData) {
      startHistoryEvent(text);
    }

    @Override
    public void stepChanged(
        final String stepName,
        final String delegateName,
        final GamePlayer player,
        final int round,
        final String displayName,
        final boolean loadedFromSavedGame) {
      handledMessages.incrementAndGet();
    }

    @Override
    public void shutDown() {}
  }
}
