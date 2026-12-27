package games.strategy.engine.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import com.google.gson.Gson;
import games.strategy.engine.chat.Chat;
import games.strategy.engine.data.gameparser.GameParser;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.engine.framework.ClientGame;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameObjectStreamFactory;
import games.strategy.engine.framework.IGame;
import games.strategy.engine.framework.ServerGame;
import games.strategy.engine.framework.startup.launcher.LaunchAction;
import games.strategy.engine.framework.startup.mc.IClientChannel;
import games.strategy.engine.framework.startup.mc.IClientChannel.DoneSelectingPlayersMessage;
import games.strategy.engine.framework.startup.mc.IObserverWaitingToJoin;
import games.strategy.engine.framework.startup.mc.IObserverWaitingToJoin.JoinGameRequest;
import games.strategy.engine.framework.startup.mc.IServerStartupRemote;
import games.strategy.engine.framework.startup.ui.PlayerTypes;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.WireMessageTypes;
import games.strategy.engine.message.json.HasEndPointImplementor;
import games.strategy.engine.message.json.HubInvoke;
import games.strategy.engine.message.wire.BooleanResponse;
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
import games.strategy.triplea.ai.weak.WeakAi;
import games.strategy.triplea.delegate.remote.IAbstractPlaceDelegate;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.delegate.remote.IPurchaseDelegate;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;
import org.triplea.domain.data.SystemId;
import org.triplea.game.server.GameRelayServer;
import org.triplea.game.server.HeadlessGameServer;
import org.triplea.game.server.HeadlessLaunchAction;
import org.triplea.http.client.web.socket.MessageEnvelope;
import org.triplea.java.Interruptibles;

/**
 * Plays all-AI games between a host and a client over a real connection, while an observer joins.
 * It shows that every message a game sends can be written, read and handled on the other side, and
 * that none is refused.
 */
class NetworkGameTest {
  private static final int ROUNDS = 3;
  private static final RemoteName ROUND_TRIP =
      new RemoteName("round-trip", IServerStartupRemote.class);
  private static final RemoteName OBSERVER =
      new RemoteName("observer", IObserverWaitingToJoin.class);

  private static final List<GameMessageType<?>> ALL_MESSAGES = WireMessageTypes.findAll();

  @TempDir private Path tempDir;

  private final LaunchAction launchAction =
      new HeadlessLaunchAction(mock(HeadlessGameServer.class));

  @BeforeAll
  static void setUp() throws IOException {
    GameTestUtils.setUp();
  }

  @ParameterizedTest
  @CsvSource({
    "minimap.xml, socket",
    "minimap.xml, relay",
    "ww2v2.xml, socket",
    "ww2v2.xml, relay",
    "WW2v3-1941.xml, socket",
    "imperialism_1974_board_game.xml, socket"
  })
  void clientAndObserverEndWithTheHostsGame(final String mapXml, final String transport)
      throws Exception {
    final Complaints complaints =
        Complaints.during(() -> playGame(mapXml, Connections.over(transport), false));

    assertThat(complaints.lines).isEmpty();
  }

  /** The observer sends every message that only others may send, as long as the game goes on. */
  @Test
  void observerCannotInterfere() throws Exception {
    final Complaints complaints =
        Complaints.during(() -> playGame("minimap.xml", Connections.overRelay(), true));

    assertThat(complaints.lines).allMatch(line -> line.contains("from observer: "));
    assertThat(complaints.lines)
        .as("on the host and on the client")
        .filteredOn(line -> line.startsWith("Refused gameChange.gameDataChanged "))
        .hasSizeGreaterThanOrEqualTo(2)
        .allMatch(line -> line.endsWith("Only the host may send this"));
    assertThat(complaints.lines)
        .as("on the host")
        .filteredOn(line -> line.startsWith("Refused move.performMoveRequest for "))
        .filteredOn(line -> line.contains("DELEGATE_REMOTE"))
        .isNotEmpty()
        .allMatch(line -> line.contains("Only the player whose step is running"));
  }

  /** A client reads the bytes of the game as Java objects. */
  @Test
  void onlyTheHostStartsTheGameOfAClient() throws Exception {
    final GameData gameOfHost = parse("ww2v2.xml");
    final GameData gameOfObserver = parse("minimap.xml");
    try (Connections connections = Connections.overRelay()) {
      final Messengers host = new Messengers(connections.host);
      final Messengers client = new Messengers(connections.client);
      final Messengers observer = new Messengers(connections.observer);
      answerRoundTrips(host);
      final CompletableFuture<ClientGame> startedClient =
          startWhenPlayersAreSelected(client, connections.clientStreams, Set.of());

      final List<Throwable> reads =
          JavaObjectReads.during(
              () -> {
                observer.sendChannelMessage(
                    IClientChannel.CHANNEL_NAME,
                    new DoneSelectingPlayersMessage(gameOfObserver.toBytes(), Map.of()));
                awaitRoundTrip(observer);
                awaitRoundTrip(client);
              });
      host.sendChannelMessage(
          IClientChannel.CHANNEL_NAME,
          new DoneSelectingPlayersMessage(gameOfHost.toBytes(), Map.of()));

      assertThat(startedClient.get(30, TimeUnit.SECONDS).getData().getGameName())
          .as("the first game that the client started")
          .isEqualTo(gameOfHost.getGameName());
      assertThat(reads).isEmpty();
    }
  }

  /**
   * What a node receives over a relay is JSON. Three messages hold a whole game in the Java form of
   * a save. A node that starts or joins a game reads it; a client that asks for one to save it,
   * with {@code GetSavedGameRequest}, only writes it to a file.
   */
  @Test
  void overARelayOnlyWholeGamesAreReadAsJavaObjects() throws Exception {
    final List<Throwable> reads =
        JavaObjectReads.during(() -> playGame("ww2v2.xml", Connections.overRelay(), false));

    final Set<String> messagesWithAWholeGame =
        Set.of(DoneSelectingPlayersMessage.class.getName(), JoinGameRequest.class.getName());
    assertThat(
            reads.stream()
                .flatMap(read -> Stream.of(read.getStackTrace()))
                .map(StackTraceElement::getClassName)
                .filter(messagesWithAWholeGame::contains))
        .as("both arrived, and reading them was noticed")
        .containsAll(messagesWithAWholeGame);
    assertThat(reads)
        .filteredOn(
            read ->
                Stream.of(read.getStackTrace())
                    .map(StackTraceElement::getClassName)
                    .noneMatch(messagesWithAWholeGame::contains))
        .isEmpty();
  }

  private static GameData parse(final String mapXml) {
    return GameParser.parse(Path.of("src", "test", "resources", "map-xmls", mapXml), false)
        .orElseThrow();
  }

  private void playGame(
      final String mapXml, final Connections openConnections, final boolean observerInterferes)
      throws Exception {
    final GameData hostData = parse(mapXml);
    try (Connections connections = openConnections) {
      connections.hostStreams.setData(hostData);
      final Map<String, PlayerTypes.Type> hostPlayers = new HashMap<>();
      final Set<String> clientPlayers = new HashSet<>();
      final Map<String, INode> remotePlayers = new HashMap<>();
      for (final GamePlayer player : hostData.getPlayerList()) {
        if (hostPlayers.size() <= clientPlayers.size()) {
          hostPlayers.put(player.getName(), PlayerTypes.WEAK_AI);
        } else {
          clientPlayers.add(player.getName());
          remotePlayers.put(player.getName(), connections.client.getLocalNode());
        }
      }

      final byte[] startOfGame = hostData.toBytes();
      final Set<Player> hostAis = hostData.getGameLoader().newPlayers(hostPlayers);
      final var hostMessengers = new Messengers(connections.host);
      answerRoundTrips(hostMessengers);
      final var hostGame =
          new ServerGame(hostData, hostAis, remotePlayers, hostMessengers, launchAction);
      hostGame.setDelegateAutosavesEnabled(false);
      hostGame.setStopGameOnDelegateExecutionStop(true);

      final CompletableFuture<ClientGame> startedClient =
          startWhenPlayersAreSelected(
              new Messengers(connections.client), connections.clientStreams, clientPlayers);
      hostMessengers.sendChannelMessage(
          IClientChannel.CHANNEL_NAME,
          new DoneSelectingPlayersMessage(
              startOfGame, hostGame.getPlayerManager().getPlayerMapping()));
      final ClientGame clientGame = startedClient.get(30, TimeUnit.SECONDS);
      hostGame.setRandomSource(
          new CryptoRandomSource(
              hostGame
                  .getPlayerManager()
                  .getRemoteOpponent(connections.host.getLocalNode(), hostData),
              hostGame));
      hostData.getGameLoader().startGame(hostGame, hostAis, launchAction, mock(Chat.class));
      hostGame.setUpGameForRunningSteps();

      final Path save = tempDir.resolve("save.tsvg");
      clientGame.saveGame(save);
      assertThat(save).isNotEmptyFile();

      final Messengers observerMessengers = new Messengers(connections.observer);
      final CompletableFuture<ClientGame> observerGame =
          startSlowlyWhenAskedToObserve(observerMessengers, connections.observerStreams);
      final IObserverWaitingToJoin observer =
          IObserverWaitingToJoin.sendingTo(
              connections.observer.getLocalNode(), OBSERVER, hostMessengers);
      final CompletableFuture<Void> observerJoins =
          CompletableFuture.runAsync(
              () -> hostGame.addObserver(observer, connections.observer.getLocalNode()));
      final AtomicBoolean interferes = new AtomicBoolean(observerInterferes);
      final CompletableFuture<Void> interference =
          CompletableFuture.runAsync(
              () -> {
                while (interferes.get()) {
                  interfere(observerMessengers, hostGame);
                }
              });
      while (!hostGame.isGameOver() && hostData.getSequence().getRound() <= ROUNDS) {
        hostGame.runNextStep();
      }
      observerJoins.join();
      interferes.set(false);
      interference.join();

      final List<String> hostState = describe(hostData);
      await()
          .atMost(Duration.ofSeconds(30))
          .untilAsserted(() -> assertThat(describe(clientGame.getData())).isEqualTo(hostState));
      await()
          .atMost(Duration.ofSeconds(30))
          .untilAsserted(
              () -> assertThat(describe(observerGame.join().getData())).isEqualTo(hostState));
      assertThat(connections.client.isConnected()).isTrue();
      assertThat(connections.observer.isConnected()).isTrue();
    }
  }

  private static void interfere(final Messengers observer, final ServerGame hostGame) {
    // Would be asked in place of the client, or besides it
    for (final GamePlayer player : hostGame.getData().getPlayerList()) {
      claim(observer, ServerGame.getRemoteName(player));
      claim(observer, ServerGame.getRemoteRandomName(player));
      claim(
          observer,
          ClientGame.getRemoteStepAdvancerName(
              hostGame.getPlayerManager().getNode(player.getName())));
    }
    for (final GameMessageType<?> type : ALL_MESSAGES) {
      if (type.getSenderRule() != SenderRule.ANYONE) {
        final MessageEnvelope message = withoutContent(type);
        observer.sendToServer(
            new HubInvoke(null, IGame.GAME_MODIFICATION_CHANNEL.getName(), message));
        assertThatThrownBy(
                () ->
                    observer.invokeRemoteMessage(
                        getDelegateOfCurrentStep(hostGame), asMessage(message), VoidAck.TYPE))
            .as("The host has no handler for some, eg: those for the setup of a game")
            .cause()
            .message()
            .matches(
                "Only the .*may send this.*|Nobody asked for this|.*Unknown message: "
                    + type.getMessageTypeId());
      }
    }
  }

  private static GameMessage asMessage(final MessageEnvelope envelope) {
    return new GameMessage() {
      @Override
      public MessageEnvelope toEnvelope() {
        return envelope;
      }
    };
  }

  private static void claim(final Messengers observer, final RemoteName remote) {
    observer.sendToServer(new HasEndPointImplementor(remote.getName()));
  }

  private static RemoteName getDelegateOfCurrentStep(final ServerGame game) {
    final IDelegate delegate = game.getData().getSequence().getStep().getDelegate();
    return ServerGame.getRemoteName(
        delegate.getRemoteType() == null ? game.getData().getDelegate("edit") : delegate);
  }

  private static MessageEnvelope withoutContent(final GameMessageType<?> type) {
    return new Gson()
        .fromJson(
            String.format(
                "{\"messageTypeId\": \"%s\", \"payload\": \"{}\"}", type.getMessageTypeId()),
            MessageEnvelope.class);
  }

  /** The client gets the game as from a host that starts one. */
  private CompletableFuture<ClientGame> startWhenPlayersAreSelected(
      final Messengers messengers,
      final GameObjectStreamFactory streams,
      final Set<String> localPlayers) {
    final CompletableFuture<ClientGame> clientGame = new CompletableFuture<>();
    IClientChannel.registerHandlers(messengers);
    final IClientChannel channel =
        mock(
            IClientChannel.class,
            invocation -> {
              if (invocation.getMethod().getName().equals("doneSelectingPlayers")) {
                clientGame.complete(
                    startClientGame(
                        invocation.getArgument(0),
                        localPlayers,
                        invocation.getArgument(1),
                        messengers,
                        streams));
              }
              return null;
            });
    messengers.registerChannelSubscriber(channel, IClientChannel.CHANNEL_NAME);
    awaitRoundTrip(messengers);
    return clientGame;
  }

  private ClientGame startClientGame(
      final byte[] bytes,
      final Set<String> localPlayers,
      final Map<String, INode> players,
      final Messengers messengers,
      final GameObjectStreamFactory streams) {
    final GameData data = GameDataManager.loadGame(new ByteArrayInputStream(bytes)).orElseThrow();
    streams.setData(data);
    final Set<Player> ais = localPlayers.stream().map(ClientAi::new).collect(Collectors.toSet());
    final var game = new ClientGame(data, ais, players, messengers);
    data.getGameLoader().startGame(game, ais, launchAction, mock(Chat.class));
    awaitRoundTrip(messengers);
    return game;
  }

  private static void answerRoundTrips(final Messengers hostMessengers) {
    registerRoundTrip(hostMessengers);
    IClientChannel.registerHandlers(hostMessengers);
    IObserverWaitingToJoin.registerHandlers(hostMessengers);
    hostMessengers.registerRemote(mock(IServerStartupRemote.class), ROUND_TRIP);
  }

  private static void registerRoundTrip(final Messengers messengers) {
    messengers.registerMessageHandler(
        IServerStartupRemote.GetServerHeadlessRequest.TYPE,
        (final IServerStartupRemote.GetServerHeadlessRequest request,
            final IServerStartupRemote host) -> new BooleanResponse(host.getIsServerHeadless()));
  }

  /** Messages arrive in order, so the host knows by now what the node registered before this. */
  private static void awaitRoundTrip(final Messengers messengers) {
    registerRoundTrip(messengers);
    messengers.invokeRemoteMessage(
        ROUND_TRIP, new IServerStartupRemote.GetServerHeadlessRequest(), BooleanResponse.TYPE);
  }

  /** The host plays on while this observer loads the game. */
  private CompletableFuture<ClientGame> startSlowlyWhenAskedToObserve(
      final Messengers messengers, final GameObjectStreamFactory streams) {
    final CompletableFuture<ClientGame> observerGame = new CompletableFuture<>();
    IObserverWaitingToJoin.registerHandlers(messengers);
    messengers.registerRemote(
        new IObserverWaitingToJoin() {
          @Override
          public void joinGame(final byte[] bytes, final Map<String, INode> players) {
            Interruptibles.sleep(500);
            observerGame.complete(startClientGame(bytes, Set.of(), players, messengers, streams));
          }

          @Override
          public void cannotJoinGame(final String reason) {}
        },
        OBSERVER);
    awaitRoundTrip(messengers);
    return observerGame;
  }

  private static List<String> describe(final GameData data) {
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      final List<String> territories =
          data.getMap().getTerritories().stream()
              .map(
                  territory ->
                      territory.getName()
                          + " of "
                          + territory.getOwner().getName()
                          + ": "
                          + territory.getUnits().stream()
                              .map(
                                  unit ->
                                      String.join(
                                          " ",
                                          unit.getId().toString(),
                                          unit.getOwner().getName(),
                                          unit.getType().getName(),
                                          String.valueOf(unit.getHits())))
                              .sorted()
                              .collect(Collectors.toList()))
              .sorted()
              .collect(Collectors.toList());
      for (final GamePlayer player : data.getPlayerList()) {
        final Map<String, Integer> resources = new TreeMap<>();
        player
            .getResources()
            .getResourcesCopy()
            .entrySet()
            .forEach(entry -> resources.put(entry.getKey().getName(), entry.getValue()));
        territories.add(player.getName() + " has " + resources);
      }
      return territories;
    }
  }

  /**
   * An AI reads the game without locking it. On a client, a change from the host can arrive while
   * it does, and then it ends its step early.
   */
  private static class ClientAi extends WeakAi {
    ClientAi(final String name) {
      super(name);
    }

    @Override
    public void purchase(
        final boolean purchaseForBid,
        final int pusToSpend,
        final IPurchaseDelegate purchaseDelegate,
        final GameData data,
        final GamePlayer player) {
      endEarlyIfChanged(
          () -> super.purchase(purchaseForBid, pusToSpend, purchaseDelegate, data, player));
    }

    @Override
    protected void move(
        final boolean nonCombat,
        final IMoveDelegate moveDelegate,
        final GameData data,
        final GamePlayer player) {
      endEarlyIfChanged(() -> super.move(nonCombat, moveDelegate, data, player));
    }

    @Override
    public void place(
        final boolean placeForBid,
        final IAbstractPlaceDelegate placeDelegate,
        final GameState data,
        final GamePlayer player) {
      endEarlyIfChanged(() -> super.place(placeForBid, placeDelegate, data, player));
    }

    private static void endEarlyIfChanged(final Runnable step) {
      try {
        step.run();
      } catch (final ConcurrentModificationException ignored) {
        // the step ends
      }
    }
  }

  /** What the nodes of this JVM log about messages that they refuse or fail to handle. */
  private static final class Complaints extends AppenderBase<ILoggingEvent> {
    final Queue<String> lines = new ConcurrentLinkedQueue<>();

    static Complaints during(final JavaObjectReads.Action action) throws Exception {
      final Complaints complaints = new Complaints();
      complaints.start();
      final Logger logger = (Logger) LoggerFactory.getLogger("games.strategy.engine.message");
      logger.setLevel(Level.INFO);
      logger.setAdditive(false);
      logger.addAppender(complaints);
      try {
        action.run();
      } finally {
        logger.detachAppender(complaints);
        logger.setAdditive(true);
        logger.setLevel(null);
      }
      return complaints;
    }

    @Override
    protected void append(final ILoggingEvent event) {
      if (event.getFormattedMessage().startsWith("Refused")
          || event.getLevel().isGreaterOrEqual(Level.WARN)) {
        lines.add(event.getFormattedMessage());
      }
    }
  }

  /** A node reads the Java objects from a socket with its own game, see the streams. */
  private record Connections(
      IServerMessenger host,
      IClientMessenger client,
      IClientMessenger observer,
      GameObjectStreamFactory hostStreams,
      GameObjectStreamFactory clientStreams,
      GameObjectStreamFactory observerStreams,
      Runnable onClose)
      implements AutoCloseable {

    static Connections over(final String transport) throws Exception {
      return transport.equals("relay") ? overRelay() : overSockets();
    }

    static Connections overSockets() throws Exception {
      final var hostStreams = new GameObjectStreamFactory(null);
      final var clientStreams = new GameObjectStreamFactory(null);
      final var observerStreams = new GameObjectStreamFactory(null);
      final var host = new ServerMessenger("host", 0, hostStreams);
      host.setAcceptNewConnections(true);
      final int port = host.getLocalNode().getPort();
      return new Connections(
          host,
          new ClientMessenger(
              "localhost", port, "client", SystemId.of("client"), clientStreams, null),
          new ClientMessenger(
              "localhost", port, "observer", SystemId.of("observer"), observerStreams, null),
          hostStreams,
          clientStreams,
          observerStreams,
          () -> {});
    }

    static Connections overRelay() throws Exception {
      final var relay = new GameRelayServer(0);
      relay.start();
      final var uri = GameRelayServer.createLocalhostConnectionUri(relay.getPort());
      return new Connections(
          new WebsocketServerMessenger(uri, "game", "host"),
          new WebsocketClientMessenger(uri, "game", "client"),
          new WebsocketClientMessenger(uri, "game", "observer"),
          new GameObjectStreamFactory(null),
          new GameObjectStreamFactory(null),
          new GameObjectStreamFactory(null),
          relay::stop);
    }

    @Override
    public void close() {
      observer.shutDown();
      client.shutDown();
      host.shutDown();
      onClose.run();
    }
  }
}
