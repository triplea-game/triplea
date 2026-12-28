package games.strategy.engine.framework.startup.mc;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static games.strategy.engine.framework.CliProperties.LOBBY_GAME_COMMENTS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import games.strategy.engine.chat.Chat;
import games.strategy.engine.chat.ChatMessage;
import games.strategy.engine.chat.MessengersChatTransmitter;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.framework.relay.RelayGame;
import games.strategy.engine.framework.startup.launcher.LaunchAction;
import games.strategy.engine.framework.startup.launcher.ServerLauncher;
import games.strategy.engine.framework.startup.login.ClientLogin;
import games.strategy.engine.framework.startup.login.ClientLoginUi;
import games.strategy.engine.framework.startup.mc.messages.ModeratorMessage;
import games.strategy.engine.framework.startup.ui.PlayerTypes;
import games.strategy.engine.framework.startup.ui.panels.main.game.selector.GameSelectorModel;
import games.strategy.engine.message.MessageContext;
import games.strategy.engine.message.wire.BooleanResponse;
import games.strategy.engine.message.wire.VoidAck;
import games.strategy.net.ClientMessenger;
import games.strategy.net.DefaultObjectStreamFactory;
import games.strategy.net.IMessenger;
import games.strategy.net.INode;
import games.strategy.net.IServerMessenger;
import games.strategy.net.MessengerTestUtils;
import games.strategy.net.Messengers;
import games.strategy.net.Node;
import games.strategy.net.websocket.transport.FakeLobby;
import games.strategy.net.websocket.transport.WebsocketClientMessenger;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.IOException;
import java.io.Serializable;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.triplea.domain.data.SystemId;
import org.triplea.domain.data.UserName;
import org.triplea.game.server.GameRelayServer;
import org.triplea.java.Interruptibles;

class ServerModelTest extends AbstractClientSettingTestCase {

  /**
   * The relay ignores a player without a name, so the host waits to be let in while its relay is
   * already running. Interrupting that wait makes hosting fail at that point.
   */
  @Test
  @DisplayName("When hosting over the relay fails after the relay started, its port is freed")
  void relayIsStoppedWhenHostCannotJoinIt() throws Exception {
    ClientSetting.useWebsocketTransport.setValue(true);
    final int port = findFreePort();
    final LaunchAction launchAction = mock(LaunchAction.class);
    when(launchAction.getFallbackConnection(any()))
        .thenReturn(Optional.of(ServerConnectionProps.builder().name(" ").port(port).build()));
    final ServerModel serverModel = new ServerModel(new GameSelectorModel(), launchAction);
    final AtomicBoolean hosting = new AtomicBoolean(true);

    final Thread hostingThread = new Thread(() -> hosting.set(serverModel.initialize()));
    hostingThread.start();
    await().atMost(Duration.ofSeconds(10)).until(() -> canConnectTo(port));
    hostingThread.interrupt();
    hostingThread.join(10_000);

    assertThat(hosting).isFalse();
    await().atMost(Duration.ofSeconds(5)).until(() -> canListenOn(port));
  }

  @Test
  void playersAreTakenForTheNodeThatAsks() throws Exception {
    final int port = findFreePort();
    final LaunchAction launchAction = mock(LaunchAction.class);
    when(launchAction.getFallbackConnection(any()))
        .thenReturn(Optional.of(ServerConnectionProps.builder().name("host").port(port).build()));
    final IServerStartupRemote startupRemote = mock(IServerStartupRemote.class);
    when(launchAction.getStartupRemote(any())).thenReturn(startupRemote);
    final ServerModel serverModel = new ServerModel(new GameSelectorModel(), launchAction);
    assertThat(serverModel.initialize()).isTrue();
    final ClientMessenger clientMessenger =
        new ClientMessenger("localhost", port, "client", SystemId.of("client"));
    try {
      final Messengers client = new Messengers(clientMessenger);
      ServerModel.registerMessageHandlers(client);
      when(startupRemote.isGameStarted(client.getLocalNode())).thenReturn(true);

      client.invokeRemoteMessage(
          ServerModel.SERVER_REMOTE_NAME,
          new IServerStartupRemote.TakePlayerRequest("Germans"),
          VoidAck.TYPE);
      client.invokeRemoteMessage(
          ServerModel.SERVER_REMOTE_NAME,
          new IServerStartupRemote.ReleasePlayerRequest("Italians"),
          VoidAck.TYPE);
      final boolean gameStarted =
          client
              .invokeRemoteMessage(
                  ServerModel.SERVER_REMOTE_NAME,
                  new IServerStartupRemote.IsGameStartedRequest(),
                  BooleanResponse.TYPE)
              .isValue();

      verify(startupRemote).takePlayer(client.getLocalNode(), "Germans");
      verify(startupRemote).releasePlayer(client.getLocalNode(), "Italians");
      assertThat(gameStarted).isTrue();
    } finally {
      clientMessenger.shutDown();
      serverModel.cancel();
    }
  }

  @Test
  void clientTakesOnlyAFreeCountryAndReleasesOnlyItsOwn() throws Exception {
    final int port = findFreePort();
    final LaunchAction launchAction = mock(LaunchAction.class);
    when(launchAction.getFallbackConnection(any()))
        .thenReturn(Optional.of(ServerConnectionProps.builder().name("host").port(port).build()));
    final AtomicReference<IServerStartupRemote.ServerModelView> requestsOfClients =
        new AtomicReference<>();
    when(launchAction.getStartupRemote(any()))
        .thenAnswer(
            invocation -> {
              requestsOfClients.set(invocation.getArgument(0));
              return mock(IServerStartupRemote.class);
            });
    final GameSelectorModel gameSelectorModel = new GameSelectorModel();
    gameSelectorModel.setGameData(TestMapGameData.MINIMAP.getGameData());
    final ServerModel serverModel = new ServerModel(gameSelectorModel, launchAction);
    assertThat(serverModel.initialize()).isTrue();
    IMessenger first = null;
    IMessenger second = null;
    try {
      first = connect(port, "first");
      second = connect(port, "second");
      final IServerStartupRemote.ServerModelView requests = requestsOfClients.get();
      serverModel.releasePlayer("Russians");

      send(first, () -> requests.takePlayer("Russians"));
      send(second, () -> requests.takePlayer("Russians"));
      send(second, () -> requests.takePlayer("Italians"));
      send(second, () -> requests.releasePlayer("Russians"));
      assertThat(serverModel.getPlayersToNodeListing())
          .containsExactlyInAnyOrderEntriesOf(Map.of("Russians", "first", "Italians", "host"));

      send(first, () -> requests.releasePlayer("Russians"));
      send(second, () -> requests.takePlayer("Russians"));
      assertThat(serverModel.getPlayersToNodeListing()).containsEntry("Russians", "second");

      second.shutDown();
      await()
          .atMost(Duration.ofSeconds(5))
          .until(() -> serverModel.getPlayersToNodeListing().get("Russians") == null);
    } finally {
      MessengerTestUtils.shutDownQuietly(first);
      MessengerTestUtils.shutDownQuietly(second);
      serverModel.cancel();
    }
  }

  /** On a bot, every player can do this, and an enabled country is free. */
  @Test
  void enablingACountryAgainDoesNotTakeItFromItsPlayer() throws Exception {
    final LaunchAction launchAction = mock(LaunchAction.class);
    when(launchAction.shouldMinimizeExpensiveAiUse()).thenReturn(true);
    final int port = findFreePort();
    when(launchAction.getFallbackConnection(any()))
        .thenReturn(Optional.of(ServerConnectionProps.builder().name("bot").port(port).build()));
    final AtomicReference<IServerStartupRemote.ServerModelView> requestsOfClients =
        new AtomicReference<>();
    when(launchAction.getStartupRemote(any()))
        .thenAnswer(
            invocation -> {
              requestsOfClients.set(invocation.getArgument(0));
              return mock(IServerStartupRemote.class);
            });
    final GameSelectorModel gameSelectorModel = new GameSelectorModel();
    final GameData gameData = TestMapGameData.MINIMAP.getGameData();
    gameData
        .getPlayerList()
        .addPlayerId(new GamePlayer("Swiss", true, true, "Human", false, gameData));
    gameSelectorModel.setGameData(gameData);
    final ServerModel serverModel = new ServerModel(gameSelectorModel, launchAction);
    assertThat(serverModel.initialize()).isTrue();
    IMessenger first = null;
    try {
      first = connect(port, "first");
      assertThat(serverModel.getPlayersAllowedToBeDisabled()).containsExactly("Swiss");
      final IServerStartupRemote.ServerModelView requests = requestsOfClients.get();
      send(first, () -> requests.takePlayer("Swiss"));
      send(first, () -> requests.takePlayer("Russians"));

      requests.enablePlayer("Swiss");
      requests.enablePlayer("Russians");
      requests.disablePlayer("Russians");
      assertThat(serverModel.getPlayersToNodeListing())
          .containsEntry("Swiss", "first")
          .containsEntry("Russians", "first");

      requests.disablePlayer("Swiss");
      assertThat(serverModel.getPlayersToNodeListing()).containsEntry("Swiss", "bot");
      requests.enablePlayer("Swiss");
      assertThat(serverModel.getPlayersToNodeListing()).containsEntry("Swiss", null);
    } finally {
      MessengerTestUtils.shutDownQuietly(first);
      serverModel.cancel();
    }
  }

  /**
   * A player whose map download ends during a launch asks whether the game runs. They were in the
   * room before, so they get the game with the launch. One who is still joining missed the message
   * that starts it.
   */
  @Test
  void onlyPlayersWhoWereNotInTheRoomBeforeTheLaunchAreLate() throws Exception {
    final LaunchAction launchAction = mock(LaunchAction.class);
    when(launchAction.getDefaultLocalPlayerType()).thenReturn(PlayerTypes.PRO_AI);
    final int port = findFreePort();
    when(launchAction.getFallbackConnection(any()))
        .thenReturn(Optional.of(ServerConnectionProps.builder().name("host").port(port).build()));
    final AtomicReference<IServerStartupRemote.ServerModelView> requestsOfClients =
        new AtomicReference<>();
    when(launchAction.getStartupRemote(any()))
        .thenAnswer(
            invocation -> {
              requestsOfClients.set(invocation.getArgument(0));
              return mock(IServerStartupRemote.class);
            });
    final GameSelectorModel gameSelectorModel = new GameSelectorModel();
    gameSelectorModel.setGameData(TestMapGameData.MINIMAP.getGameData());
    final ServerModel serverModel = new ServerModel(gameSelectorModel, launchAction);
    assertThat(serverModel.initialize()).isTrue();
    IMessenger inRoom = null;
    IMessenger joining = null;
    try {
      inRoom = connect(port, "inRoom");
      joining = connect(port, "joining");
      final IServerStartupRemote.ServerModelView requests = requestsOfClients.get();
      send(inRoom, requests::getPlayerListing);
      serverModel.setServerLauncher(serverModel.getLauncher().orElseThrow());
      send(joining, requests::getPlayerListing);

      assertThat(requests.isGameStarted(inRoom.getLocalNode())).isFalse();
      assertThat(requests.isGameStarted(joining.getLocalNode())).isTrue();
    } finally {
      MessengerTestUtils.shutDownQuietly(inRoom);
      MessengerTestUtils.shutDownQuietly(joining);
      serverModel.setServerLauncher(null);
      serverModel.cancel();
    }
  }

  private static IMessenger connect(final int port, final String name) throws IOException {
    return new ClientMessenger(
        "localhost",
        port,
        name,
        SystemId.of(name),
        new DefaultObjectStreamFactory(),
        new ClientLogin(mock(ClientLoginUi.class)));
  }

  /** The host goes by the connection, so the name in the message is not the player's. */
  private static void send(final IMessenger client, final Runnable request) {
    MessageContext.setSenderNodeForThread(
        new Node("name in the message", client.getLocalNode().getSocketAddress()));
    try {
      request.run();
    } finally {
      MessageContext.setSenderNodeForThread(null);
    }
  }

  @Test
  @Timeout(60)
  void addsObserverOnceWhenItAsksAgainWhileItLoadsTheGame() throws Exception {
    final LaunchAction launchAction = mock(LaunchAction.class);
    when(launchAction.getFallbackConnection(any()))
        .thenReturn(
            Optional.of(ServerConnectionProps.builder().name("host").port(findFreePort()).build()));
    final AtomicReference<IServerStartupRemote.ServerModelView> requestsOfClients =
        new AtomicReference<>();
    when(launchAction.getStartupRemote(any()))
        .thenAnswer(
            invocation -> {
              requestsOfClients.set(invocation.getArgument(0));
              return mock(IServerStartupRemote.class);
            });
    final ServerModel serverModel = new ServerModel(new GameSelectorModel(), launchAction);
    assertThat(serverModel.initialize()).isTrue();
    final IServerStartupRemote.ServerModelView view = requestsOfClients.get();
    final INode observer = new Node("observer", InetAddress.getLoopbackAddress(), 3301);
    final CountDownLatch gameLoaded = new CountDownLatch(1);
    final CountDownLatch loading = new CountDownLatch(1);
    final ServerLauncher launcher = mock(ServerLauncher.class);
    doAnswer(
            invocation -> {
              loading.countDown();
              return gameLoaded.await(20, TimeUnit.SECONDS);
            })
        .when(launcher)
        .addObserver(any(), eq(observer));
    serverModel.setServerLauncher(launcher);

    final var firstAnswer =
        CompletableFuture.supplyAsync(
            () -> view.isGameStarted(observer), Thread::startVirtualThread);
    Interruptibles.await(loading);
    try {
      final var secondAnswer =
          CompletableFuture.supplyAsync(
              () -> view.isGameStarted(observer), Thread::startVirtualThread);
      assertThat(secondAnswer)
          .failsWithin(Duration.ofSeconds(5))
          .withThrowableOfType(ExecutionException.class)
          .withMessageContaining("Still answering the previous request of observer");
    } finally {
      gameLoaded.countDown();
      serverModel.cancel();
    }

    assertThat(firstAnswer.join()).isTrue();
    verify(launcher).addObserver(any(), eq(observer));
  }

  /** Hosts over a real relay, with an HTTP server in place of the lobby. */
  @Nested
  class GameOnRelayServer {
    private final FakeLobby lobby = new FakeLobby();
    private final WireMockServer lobbyServer = new WireMockServer(0);
    private final LaunchAction launchAction = mock(LaunchAction.class);
    private GameRelayServer relay;
    private ServerModel serverModel;

    @BeforeEach
    void startServers() throws IOException {
      System.setProperty(LOBBY_GAME_COMMENTS, "comments");
      lobbyServer.start();
      lobbyServer.stubFor(WireMock.any(anyUrl()).willReturn(aResponse().withBody("true")));
      relay =
          new GameRelayServer(
              new InetSocketAddress(InetAddress.getLoopbackAddress(), 0),
              lobby.passVerifier,
              Set.of());
      relay.start();
    }

    @AfterEach
    void stopAll() {
      serverModel.cancel();
      relay.stop();
      lobbyServer.stop();
      System.clearProperty(LOBBY_GAME_COMMENTS);
    }

    private boolean host() {
      final RelayGame relayGame =
          lobby.relayGameToHost(
              GameRelayServer.createLocalhostConnectionUri(relay.getPort()),
              URI.create(lobbyServer.baseUrl()),
              "reserved-id",
              "ann");
      when(launchAction.getFallbackConnection(any()))
          .thenReturn(Optional.of(ServerConnectionProps.forRelayGame(relayGame)));
      when(launchAction.getStartupRemote(any())).thenReturn(mock(IServerStartupRemote.class));
      serverModel = new ServerModel(new GameSelectorModel(), launchAction);
      return serverModel.initialize();
    }

    @Test
    @DisplayName("The host lists the game under the ID and with the key from the reservation")
    void listsGame() {
      assertThat(host()).isTrue();

      assertThat(serverModel.getMessenger().isOnRelayServer()).isTrue();
      assertThat(serverModel.getMessenger().getLocalNode().getName()).isEqualTo("ann");
      lobbyServer.verify(
          1,
          postRequestedFor(urlEqualTo("/lobby/relay-games/post"))
              .withHeader("Authorization", equalTo("Bearer host-api-key"))
              .withRequestBody(matchingJsonPath("$.gameId", equalTo("reserved-id")))
              .withRequestBody(matchingJsonPath("$.lobbyGame.comments", equalTo("comments"))));
      lobbyServer.verify(0, postRequestedFor(urlEqualTo("/lobby/games/post-game")));
    }

    private WebsocketClientMessenger join(final String playerName) throws IOException {
      return new WebsocketClientMessenger(
          GameRelayServer.createLocalhostConnectionUri(relay.getPort()),
          lobby.guestPass("reserved-id", playerName));
    }

    @Test
    @DisplayName(
        "The host can mute, disconnect and ban a player from the chat, and nobody else can")
    void moderatorActions() throws Exception {
      host();
      final IServerMessenger ann = serverModel.getMessenger();
      final List<Serializable> receivedByHost = new CopyOnWriteArrayList<>();
      ann.addMessageListener((msg, from) -> receivedByHost.add(msg));
      final WebsocketClientMessenger bob = join("bob");
      final WebsocketClientMessenger cid = join("cid");
      try {
        final List<String> problemsOfBob = new CopyOnWriteArrayList<>();
        bob.addErrorListener(problem -> problemsOfBob.add(problem.getMessage()));
        final Chat chatOfBob = newChat(bob);
        final Chat chatOfCid = newChat(cid);

        final ModeratorMessage fromBob = ModeratorMessage.newDisconnect("cid");
        bob.send(fromBob, bob.getServerNode());
        await().until(() -> receivedByHost.contains(fromBob));
        assertThat(ann.getPlayerNames()).containsExactlyInAnyOrder("ann", "bob", "cid");

        ann.send(ModeratorMessage.newToggleMute("bob"), ann.getServerNode());
        chatOfBob.sendMessage("while muted");
        // the host handles the messages of one player in order
        final ModeratorMessage afterChat = ModeratorMessage.newBan("cid");
        bob.send(afterChat, bob.getServerNode());
        await().until(() -> receivedByHost.contains(afterChat));
        ann.send(ModeratorMessage.newToggleMute("bob"), ann.getServerNode());
        chatOfBob.sendMessage("after unmuting");
        await().until(() -> chatOfCid.getChatHistory().size() == 3);
        assertThat(chatOfCid.getChatHistory())
            .containsExactly(
                new ChatMessage(UserName.of("ann"), "bob was muted"),
                new ChatMessage(UserName.of("ann"), "bob can talk again"),
                new ChatMessage(UserName.of("bob"), "after unmuting"));

        ann.send(ModeratorMessage.newDisconnect("bob"), ann.getServerNode());
        await().until(() -> !problemsOfBob.isEmpty());
        assertThat(problemsOfBob).containsExactly("Removed by host");
        assertThat(ann.getPlayerNames()).containsExactlyInAnyOrder("ann", "cid");

        ann.send(ModeratorMessage.newBan("cid"), ann.getServerNode());
        await().until(() -> !cid.isConnected());
        assertThatThrownBy(() -> join("cid")).hasMessageContaining("banned");
      } finally {
        bob.shutDown();
        cid.shutDown();
      }
    }

    private Chat newChat(final IMessenger messenger) {
      final Messengers messengers = new Messengers(messenger);
      ServerModel.registerMessageHandlers(messengers);
      return new Chat(new MessengersChatTransmitter(ServerModel.CHAT_NAME, messengers));
    }

    @Test
    @DisplayName("When the host loses the relay, the game leaves the lobby and the player is told")
    void relayLost() {
      host();

      relay.stop();

      await()
          .atMost(Duration.ofSeconds(10))
          .untilAsserted(
              () ->
                  lobbyServer.verify(
                      postRequestedFor(urlEqualTo("/lobby/games/remove-game"))
                          .withRequestBody(containing("reserved-id"))));
      await()
          .atMost(Duration.ofSeconds(10))
          .untilAsserted(
              () -> verify(launchAction).handleError(startsWith("Your game has lost its")));
    }

    @Test
    @DisplayName("A host whom the relay refuses is told why, and the game is not listed")
    void relayRefuses() {
      relay.startDraining();

      assertThat(host()).isFalse();

      verify(launchAction)
          .handleError(
              "Could not host the game: This server is about to restart and takes no new games."
                  + " Start again from the lobby.");
      lobbyServer.verify(0, postRequestedFor(urlEqualTo("/lobby/relay-games/post")));
    }
  }

  private static int findFreePort() throws IOException {
    try (ServerSocket socket = new ServerSocket(0)) {
      return socket.getLocalPort();
    }
  }

  private static boolean canConnectTo(final int port) {
    try (Socket socket = new Socket("localhost", port)) {
      return socket.isConnected();
    } catch (final IOException e) {
      return false;
    }
  }

  private static boolean canListenOn(final int port) {
    try (ServerSocket socket = new ServerSocket(port)) {
      return socket.isBound();
    } catch (final IOException e) {
      return false;
    }
  }
}
