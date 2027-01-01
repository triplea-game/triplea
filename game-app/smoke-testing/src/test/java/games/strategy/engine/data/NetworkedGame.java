package games.strategy.engine.data;

import static org.mockito.Mockito.mock;

import games.strategy.engine.chat.Chat;
import games.strategy.engine.data.gameparser.GameParser;
import games.strategy.engine.framework.ClientGame;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameObjectStreamFactory;
import games.strategy.engine.framework.IGame;
import games.strategy.engine.framework.IGameModifiedChannel;
import games.strategy.engine.framework.ServerGame;
import games.strategy.engine.framework.message.PlayerListing;
import games.strategy.engine.framework.startup.launcher.IServerReady;
import games.strategy.engine.framework.startup.mc.IObserverWaitingToJoin;
import games.strategy.engine.framework.startup.ui.PlayerTypes;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.wire.VoidAck;
import games.strategy.engine.player.Player;
import games.strategy.engine.random.CryptoRandomSource;
import games.strategy.net.ClientMessenger;
import games.strategy.net.IClientMessenger;
import games.strategy.net.INode;
import games.strategy.net.IServerMessenger;
import games.strategy.net.Messengers;
import games.strategy.net.ServerMessenger;
import games.strategy.net.websocket.transport.WebsocketClientMessenger;
import games.strategy.net.websocket.transport.WebsocketServerMessenger;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapInstaller;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import lombok.Getter;
import org.triplea.domain.data.SystemId;
import org.triplea.game.server.GameRelayServer;
import org.triplea.game.server.HeadlessGameServer;
import org.triplea.game.server.HeadlessLaunchAction;
import org.triplea.java.Interruptibles;

/**
 * An all-AI game between a host and a client that share only a network connection. The host and the
 * client play every other player each. At every step start, the host waits until each other node
 * has started the step too, and compares that node's copy of the game with its own.
 */
final class NetworkedGame implements AutoCloseable {
  enum Transport {
    RELAY,
    SOCKET
  }

  private static final RemoteName HOST_KNOWS_LISTENERS =
      new RemoteName("host knows listeners", IServerReady.class);
  private static final int TIMEOUT_SECONDS = 60;

  private final Transport transport;
  private final HeadlessLaunchAction launchAction =
      new HeadlessLaunchAction(mock(HeadlessGameServer.class));
  private final GameRelayServer relay = new GameRelayServer(0);
  private final Messengers hostMessengers;
  private final Map<String, INode> nodesByPlayer;
  @Getter private final ServerGame hostGame;
  private final List<RemoteNode> remoteNodes = new CopyOnWriteArrayList<>();

  private @Nullable String waitingObserver;

  /** What differed, by step start. */
  @Getter private final List<String> differences = new CopyOnWriteArrayList<>();

  /** How many copies of the game were compared with the host's. */
  @Getter private volatile int comparisons;

  /** A client or an observer. */
  private record RemoteNode(
      String name, Messengers messengers, GameData data, BlockingQueue<String> startedSteps) {}

  /** How many messages about the game the host has sent, and the client has handled. */
  private final AtomicInteger sentByHost = new AtomicInteger();

  private final AtomicInteger handledByClient = new AtomicInteger();

  NetworkedGame(final String mapXml, final Transport transport) throws Exception {
    this.transport = transport;
    final PlayerTypes.Type hostAi = TechBuyingAi.forHost(this::joinWaitingObserver);
    final PlayerTypes.Type clientAi = TechBuyingAi.forClient(this::waitForChanges);
    final GameData hostData = loadInstalledMap(mapXml);
    relay.start();
    final var hostStreams = new GameObjectStreamFactory(hostData);
    hostMessengers = new Messengers(newHostMessenger(hostStreams));
    final var clientStreams = new GameObjectStreamFactory(null);
    final var clientMessengers = new Messengers(newClientMessenger("client", clientStreams));

    final Map<String, PlayerTypes.Type> hostPlayers = new HashMap<>();
    final Map<String, PlayerTypes.Type> clientPlayers = new HashMap<>();
    final Map<String, INode> remotePlayers = new HashMap<>();
    for (final GamePlayer player : hostData.getPlayerList()) {
      if (hostPlayers.size() <= clientPlayers.size()) {
        hostPlayers.put(player.getName(), hostAi);
      } else {
        clientPlayers.put(player.getName(), clientAi);
        remotePlayers.put(player.getName(), clientMessengers.getLocalNode());
      }
    }

    // As 'ServerLauncher' does
    final Map<String, Boolean> enabledPlayers =
        hostData.getPlayerList().getPlayers().stream()
            .collect(Collectors.toMap(GamePlayer::getName, player -> true));
    new PlayerListing(enabledPlayers, hostPlayers, "", "")
        .doPreGameStartDataModifications(hostData);
    final byte[] startingGame =
        hostMessengers.sendsJson()
            ? GameDataManager.copyAsTextOnly(hostData).get()
            : hostData.toBytes();
    final Set<Player> hostAis = hostData.getGameLoader().newPlayers(hostPlayers);
    hostGame = new ServerGame(hostData, hostAis, remotePlayers, hostMessengers, launchAction);
    hostGame.setDelegateAutosavesEnabled(false);
    hostGame.setStopGameOnDelegateExecutionStop(true);
    nodesByPlayer = hostGame.getPlayerManager().getPlayerMapping();
    hostMessengers.registerChannelSubscriber(
        new GameListener(sentByHost, this::compareWithRemoteNodes),
        IGame.GAME_MODIFICATION_CHANNEL);

    IServerReady.registerHandlers(hostMessengers);
    hostMessengers.registerRemote((IServerReady) () -> {}, HOST_KNOWS_LISTENERS);
    startRemoteGame(
        "client", clientMessengers, clientStreams, startingGame, clientPlayers, handledByClient);
    waitUntilHostKnowsListeners(clientMessengers);

    hostGame.setRandomSource(
        new CryptoRandomSource(
            hostGame.getPlayerManager().getRemoteOpponent(hostMessengers.getLocalNode(), hostData),
            hostGame));
    hostData.getGameLoader().startGame(hostGame, hostAis, launchAction, mock(Chat.class));
    hostGame.setUpGameForRunningSteps();
  }

  /** A game over the relay is sent as text, which each side reads with its installed map. */
  private static GameData loadInstalledMap(final String mapXml) throws IOException {
    final Path source = Path.of("src", "test", "resources", "map-xmls", mapXml);
    final Path mapsFolder = ClientSetting.mapFolderOverride.getValueOrThrow();
    return GameParser.parse(TestMapInstaller.installMap(mapsFolder, mapXml, source), false)
        .orElseThrow();
  }

  private IServerMessenger newHostMessenger(final GameObjectStreamFactory streams)
      throws IOException {
    if (transport == Transport.RELAY) {
      return new WebsocketServerMessenger(
          GameRelayServer.createLocalhostConnectionUri(relay.getPort()), "game", "host");
    }
    final var messenger = new ServerMessenger("host", 0, streams);
    messenger.setAcceptNewConnections(true);
    return messenger;
  }

  private IClientMessenger newClientMessenger(
      final String name, final GameObjectStreamFactory streams) throws IOException {
    if (transport == Transport.RELAY) {
      return new WebsocketClientMessenger(
          GameRelayServer.createLocalhostConnectionUri(relay.getPort()), "game", name);
    }
    return new ClientMessenger(
        "localhost",
        hostMessengers.getLocalNode().getPort(),
        name,
        SystemId.of(name),
        streams,
        null);
  }

  private void startRemoteGame(
      final String name,
      final Messengers messengers,
      final GameObjectStreamFactory streams,
      final byte[] game,
      final Map<String, PlayerTypes.Type> players,
      final AtomicInteger handledMessages)
      throws IOException {
    final GameData data =
        messengers.sendsJson()
            ? GameDataManager.loadTextGame(game)
            : GameDataManager.loadGame(new ByteArrayInputStream(game)).orElseThrow();
    streams.setData(data);
    final Set<Player> ais = data.getGameLoader().newPlayers(players);
    final var remoteGame = new ClientGame(data, ais, nodesByPlayer, messengers);
    final BlockingQueue<String> startedSteps = new LinkedBlockingQueue<>();
    messengers.registerChannelSubscriber(
        new GameListener(handledMessages, startedSteps::add), IGame.GAME_MODIFICATION_CHANNEL);
    data.getGameLoader().startGame(remoteGame, ais, launchAction, mock(Chat.class));
    remoteNodes.add(new RemoteNode(name, messengers, data, startedSteps));
  }

  /** Returns once the observer has a copy of the game and is ready for what happens next. */
  void joinObserver(final String name) throws IOException {
    final var streams = new GameObjectStreamFactory(null);
    final var messengers = new Messengers(newClientMessenger(name, streams));
    final var observerName = new RemoteName("observer " + name, IObserverWaitingToJoin.class);
    IObserverWaitingToJoin.registerHandlers(messengers);
    messengers.registerRemote(
        new IObserverWaitingToJoin() {
          @Override
          public void joinGame(final byte[] game, final Map<String, INode> players) {
            try {
              startRemoteGame(name, messengers, streams, game, Map.of(), new AtomicInteger());
            } catch (final IOException e) {
              throw new UncheckedIOException(e);
            }
          }

          @Override
          public void cannotJoinGame(final String reason) {
            differences.add(name + " could not join: " + reason);
          }
        },
        observerName);
    waitUntilHostKnowsListeners(messengers);
    hostGame.addObserver(
        IObserverWaitingToJoin.sendingTo(messengers.getLocalNode(), observerName, hostMessengers),
        messengers.getLocalNode());
  }

  GameData getClientData() {
    return remoteNodes.get(0).data;
  }

  /** Lets the observer join while a player of the host is in the middle of a step. */
  void joinObserverDuringNextStep(final String name) {
    waitingObserver = name;
  }

  /** Runs on the host's game thread, between two actions of a player. */
  private void joinWaitingObserver() {
    if (waitingObserver != null) {
      final String name = waitingObserver;
      waitingObserver = null;
      try {
        joinObserver(name);
      } catch (final IOException e) {
        throw new UncheckedIOException(e);
      }
    }
  }

  /** The host handles a node's messages in order, so it has seen all before one it answers. */
  private static void waitUntilHostKnowsListeners(final Messengers messengers) {
    IServerReady.registerHandlers(messengers);
    messengers.invokeRemoteMessage(
        HOST_KNOWS_LISTENERS, new IServerReady.ClientReadyRequest(), VoidAck.TYPE);
  }

  /** Runs on the client: returns once it has made every change that the host has made. */
  private void waitForChanges() {
    final int expected = sentByHost.get();
    final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
    while (handledByClient.get() < expected && System.nanoTime() < deadline) {
      Interruptibles.sleep(1);
    }
  }

  /** Plays until the round has ended, the game is over, or a copy differs from the host's. */
  void playThroughRound(final int round) {
    while (!hostGame.isGameOver()
        && differences.isEmpty()
        && hostGame.getData().getSequence().getRound() <= round) {
      hostGame.runNextStep();
    }
  }

  /** Runs on the host's game thread, which holds the game until this returns. */
  private void compareWithRemoteNodes(final String step) {
    for (final RemoteNode node : remoteNodes) {
      try {
        String nodeStep;
        do {
          nodeStep = node.startedSteps.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } while (nodeStep != null && !nodeStep.equals(step));
        if (nodeStep == null) {
          differences.add(node.name + " at " + step + ": did not start the step");
          return;
        }
      } catch (final InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      }
      GameDataComparison.findDifferences(hostGame.getData(), node.data)
          .forEach(difference -> differences.add(node.name + " at " + step + ": " + difference));
      comparisons++;
    }
  }

  @Override
  public void close() {
    if (!hostGame.isGameOver()) {
      hostGame.stopGame();
    }
    remoteNodes.forEach(node -> node.messengers.shutDown());
    hostMessengers.shutDown();
    relay.stop();
  }

  /** Must subscribe after the game's own listener, which makes the changes. */
  private record GameListener(AtomicInteger handledMessages, Consumer<String> onStepStart)
      implements IGameModifiedChannel {
    @Override
    public void stepChanged(
        final String stepName,
        final String delegateName,
        final GamePlayer player,
        final int round,
        final String displayName,
        final boolean loadedFromSavedGame) {
      handledMessages.incrementAndGet();
      onStepStart.accept("round " + round + " " + stepName);
    }

    @Override
    public void gameDataChanged(final Change change) {
      handledMessages.incrementAndGet();
    }

    @Override
    public void startHistoryEvent(final String event, final Object renderingData) {
      handledMessages.incrementAndGet();
    }

    @Override
    public void startHistoryEvent(final String event) {
      handledMessages.incrementAndGet();
    }

    @Override
    public void addChildToEvent(final String text, final Object renderingData) {
      handledMessages.incrementAndGet();
    }

    @Override
    public void shutDown() {}
  }
}
