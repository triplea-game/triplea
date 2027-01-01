package games.strategy.engine.framework.startup.mc;

import static games.strategy.triplea.xml.TestMapInstaller.installMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.gameparser.GameParser;
import games.strategy.engine.framework.CliProperties;
import games.strategy.engine.framework.ClientGame;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameModifiedMessages;
import games.strategy.engine.framework.GameObjectStreamFactory;
import games.strategy.engine.framework.IGame;
import games.strategy.engine.framework.IGameModifiedChannel;
import games.strategy.engine.framework.message.PlayerListing;
import games.strategy.engine.framework.relay.NextHost;
import games.strategy.engine.framework.startup.launcher.IServerReady;
import games.strategy.engine.framework.startup.launcher.LaunchAction;
import games.strategy.engine.framework.startup.ui.PlayerTypes;
import games.strategy.engine.framework.startup.ui.panels.main.game.selector.GameSelectorModel;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.player.Player;
import games.strategy.net.INode;
import games.strategy.net.IServerMessenger;
import games.strategy.net.Messengers;
import games.strategy.net.ServerMessenger;
import games.strategy.net.websocket.transport.WebsocketServerMessenger;
import games.strategy.net.websocket.transport.WebsocketTransport;
import games.strategy.triplea.delegate.EndRoundDelegate;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.triplea.game.chat.ChatModel;
import org.triplea.game.server.GameRelayServer;
import org.triplea.io.FileUtils;

/** Runs over a real connection, since the host ends a game with messages on two channels. */
class ClientModelTest extends AbstractClientSettingTestCase {
  private static final int TIMEOUT_MILLIS = 10_000;
  private static final Map<String, String> CLIENT_PLAYS_RUSSIANS = Map.of("Russians", "client");
  private static final Map<String, String> CLIENT_OBSERVES = Map.of("Russians", "host");

  private final GameData gameData = TestMapGameData.MINIMAP.getGameData();
  private final IServerStartupRemote startupRemote = mock(IServerStartupRemote.class);
  private final Semaphore readyClients = new Semaphore(0);
  private final ClientModelUi ui = mock(ClientModelUi.class);
  private final LaunchAction launchAction = mock(LaunchAction.class);

  @TempDir private Path mapsFolder;
  private GameRelayServer relay;
  private String hostMapName = null;
  private Messengers host;
  private ClientModel client;
  private IGame clientGame;

  @AfterEach
  void disconnect() {
    System.clearProperty(CliProperties.TRIPLEA_NEXT_HOST_FILE);
    client.cancel();
    host.shutDown();
    if (relay != null) {
      relay.stop();
    }
  }

  @Test
  void playerIsAskedToSaveTheGameThatTheHostEnds() throws Exception {
    joinHost(CLIENT_PLAYS_RUSSIANS);
    hostStartsGame();
    hostPlaysCurrentStep();

    hostEndsGame();

    verify(ui).offerToSave(clientGame);
  }

  @Test
  void observerIsNotAsked() throws Exception {
    joinHost(CLIENT_OBSERVES);
    hostStartsGame();
    hostPlaysCurrentStep();

    hostEndsGame();

    verify(ui, never()).offerToSave(any());
  }

  @Test
  void playerIsNotAskedWhenTheHostIsABot() throws Exception {
    when(startupRemote.getIsServerHeadless()).thenReturn(true);
    joinHost(CLIENT_PLAYS_RUSSIANS);
    hostStartsGame();
    hostPlaysCurrentStep();

    hostEndsGame();

    verify(ui, never()).offerToSave(any());
  }

  @Test
  void playerIsNotAskedAfterAVictory() throws Exception {
    while (!(gameData.getSequence().getStep().getDelegate() instanceof EndRoundDelegate)) {
      gameData.getSequence().next();
    }
    joinHost(CLIENT_PLAYS_RUSSIANS);
    hostStartsGame();
    hostPlaysCurrentStep();

    hostEndsGame();

    verify(ui, never()).offerToSave(any());
  }

  @Test
  void playerIsNotAskedWhenTheHostGivesUpTheLaunch() throws Exception {
    joinHost(CLIENT_PLAYS_RUSSIANS);
    hostStartsGame();

    hostEndsGame();

    verify(ui, never()).offerToSave(any());
  }

  @Test
  void gameOverARelayIsText() throws Exception {
    final GameData game = parseInstalledMap();
    joinHostOverRelay();

    sendGame(GameDataManager.copyAsTextOnly(game).get());

    assertThat(readyClients.tryAcquire(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)).isTrue();
    verify(ui, never()).showCannotJoinGame(any());
  }

  @Test
  void javaSaveOverARelayIsRefused() throws Exception {
    joinHostOverRelay();

    sendGame(gameData.toBytes());

    verify(ui, timeout(TIMEOUT_MILLIS))
        .showCannotJoinGame("The game that the host sent could not be loaded.");
    verify(launchAction, never()).startGame(any(), any(), any(), any());
  }

  @Test
  void playerIsToldThatTheHostHasAnotherVersionOfTheMap() throws Exception {
    final byte[] game = GameDataManager.copyAsTextOnly(parseInstalledMap()).get();
    final Path gameXml = mapsFolder.resolve("Mini").resolve("map").resolve("games/game.xml");
    Files.writeString(gameXml, Files.readString(gameXml) + "<!-- changed -->");
    joinHostOverRelay();

    sendGame(game);

    verify(ui, timeout(TIMEOUT_MILLIS))
        .showCannotJoinGame(contains("another version of the map 'Mini'"));
  }

  @Test
  void playerIsToldThatTheMapIsMissing() throws Exception {
    final byte[] game = GameDataManager.copyAsTextOnly(parseInstalledMap()).get();
    FileUtils.deleteDirectory(mapsFolder.resolve("Mini"));
    joinHostOverRelay();

    sendGame(game);

    verify(ui, timeout(TIMEOUT_MILLIS)).showCannotJoinGame(contains("don't have the map 'Mini'"));
  }

  @Test
  void playerGoesOnWithTheNextHost() throws Exception {
    final Path nextHostFile = lobbyWindowWaitsForNextHost();
    final Path save = mapsFolder.resolve("not yet there").resolve("save.tsvg");
    when(launchAction.getAutoSaveFile()).thenReturn(save);
    when(ui.askToGoOnWithNextHost("host", "client", true)).thenReturn(true);
    playOverRelay();

    host.shutDown();

    verify(ui, timeout(TIMEOUT_MILLIS)).endProgram();
    verify(ui, never()).showConnectionLost(any());
    assertThat(NextHost.take(nextHostFile))
        .contains(new NextHost("client", clientGame.getData().getGameName()));
    assertThat(ClientSetting.defaultGameUri.getValue()).contains(save.toUri().toString());
    final GameData saved = GameDataManager.loadGame(save).orElseThrow();
    assertThat(GameDataManager.loadTextGame(GameDataManager.copyAsTextOnly(saved).get()))
        .as("The next host can send it over a relay")
        .isNotNull();
  }

  @Test
  void playerWhoDoesNotWantTheNextHostCanStillSaveTheGame() throws Exception {
    final Path nextHostFile = lobbyWindowWaitsForNextHost();
    playOverRelay();

    host.shutDown();

    verify(ui, timeout(TIMEOUT_MILLIS)).showConnectionLost("The host left the game");
    verify(ui).askToGoOnWithNextHost("host", "client", true);
    verify(ui, never()).endProgram();
    assertThat(NextHost.take(nextHostFile)).isEmpty();
  }

  @Test
  void onlyTheLobbyWindowCanGoOnWithTheNextHost() throws Exception {
    playOverRelay();

    host.shutDown();

    verify(ui, timeout(TIMEOUT_MILLIS)).showConnectionLost("The host left the game");
    verify(ui, never()).askToGoOnWithNextHost(any(), any(), anyBoolean());
  }

  private static Path lobbyWindowWaitsForNextHost() throws IOException {
    final Path file = NextHost.createFile();
    System.setProperty(CliProperties.TRIPLEA_NEXT_HOST_FILE, file.toString());
    return file;
  }

  /** The client plays the Russians. */
  private void playOverRelay() throws Exception {
    final GameData game = parseInstalledMap();
    joinHostOverRelay(CLIENT_PLAYS_RUSSIANS);
    hostStartsGame(
        GameDataManager.copyAsTextOnly(game).get(),
        Map.of("Russians", client.getClientMessenger().getLocalNode()));
    hostPlaysCurrentStep();
    await().until(() -> ((ClientGame) clientGame).isWorthSaving());
  }

  private GameData parseInstalledMap() throws IOException {
    ClientSetting.mapFolderOverride.setValue(mapsFolder);
    return GameParser.parse(installMap(mapsFolder, "Mini", "minimap.xml"), false).orElseThrow();
  }

  private void sendGame(final byte[] game) {
    sendGame(game, Map.of());
  }

  private void sendGame(final byte[] game, final Map<String, INode> players) {
    sendToClients(new IClientChannel.DoneSelectingPlayersMessage(game, players));
  }

  @Test
  void runningGameIsJoinedOnceItsMissingMapIsInstalled() throws Exception {
    ClientSetting.mapFolderOverride.setValue(mapsFolder);
    hostMapName = "Some Map";
    when(startupRemote.isGameStarted(any())).thenReturn(true);

    joinHost(CLIENT_OBSERVES);

    final ArgumentCaptor<Runnable> whenInstalled = ArgumentCaptor.forClass(Runnable.class);
    verify(ui).offerMapDownload(eq("Some Map"), whenInstalled.capture());
    assertThat(client.getMissingMap()).contains("Some Map");
    verify(startupRemote, never()).isGameStarted(any());

    installMapNamed("Some Map");
    whenInstalled.getValue().run();

    verify(startupRemote, timeout(TIMEOUT_MILLIS)).isGameStarted(any());
    assertThat(client.getMissingMap()).isEmpty();
  }

  @Test
  void runningGameIsJoinedWhenItsMapWasInstalledInAnotherWay() throws Exception {
    ClientSetting.mapFolderOverride.setValue(mapsFolder);
    hostMapName = "Some Map";
    when(startupRemote.isGameStarted(any())).thenReturn(true);
    joinHost(CLIENT_OBSERVES);

    installMapNamed("Some Map");
    sendToClients(new IClientChannel.PlayerListingChangedMessage(listing(CLIENT_OBSERVES)));

    verify(startupRemote, timeout(TIMEOUT_MILLIS)).isGameStarted(any());
  }

  @Test
  void aMapThatIsInstalledAfterTheGameEndedDoesNotJoinTheNextLaunch() throws Exception {
    ClientSetting.mapFolderOverride.setValue(mapsFolder);
    hostMapName = "Some Map";
    joinHost(CLIENT_OBSERVES);

    sendToClients(new IClientChannel.GameResetMessage());
    installMapNamed("Some Map");
    sendToClients(new IClientChannel.PlayerListingChangedMessage(listing(CLIENT_OBSERVES)));

    await().untilAsserted(() -> assertThat(client.getMissingMap()).isEmpty());
    verify(startupRemote, after(500).never()).isGameStarted(any());
  }

  @Test
  void mapIsReportedMissingWhenTheHostChangesToIt() throws Exception {
    ClientSetting.mapFolderOverride.setValue(mapsFolder);
    installMapNamed("Some Map");
    hostMapName = "Some Map";
    joinHost(CLIENT_OBSERVES);
    assertThat(client.getMissingMap()).isEmpty();

    hostMapName = "Other Map";
    sendToClients(new IClientChannel.PlayerListingChangedMessage(listing(CLIENT_OBSERVES)));

    await().untilAsserted(() -> assertThat(client.getMissingMap()).contains("Other Map"));
    verify(ui, never()).offerMapDownload(any(), any());
  }

  @Test
  void nothingIsOfferedWhenTheHostDoesNotSendItsMap() throws Exception {
    joinHost(CLIENT_OBSERVES);

    verify(ui, never()).offerMapDownload(any(), any());
    verify(startupRemote).isGameStarted(any());
  }

  private void installMapNamed(final String mapName) throws IOException {
    final Path mapFolder = Files.createDirectory(mapsFolder.resolve("installed"));
    Files.createFile(mapFolder.resolve("polygons.txt"));
    Files.writeString(
        mapFolder.resolve("map.yml"),
        "map_name: "
            + mapName
            +
"""

games:
- game_name: Game
  file_name: game.xml
""");
  }

  private void joinHost(final Map<String, String> playersToNodes) throws IOException {
    final ServerMessenger hostMessenger =
        new ServerMessenger("host", 0, new GameObjectStreamFactory(gameData));
    hostMessenger.setAcceptNewConnections(true);
    joinHost(hostMessenger, hostMessenger.getLocalNode().getPort(), playersToNodes);
  }

  private void joinHostOverRelay() throws IOException {
    joinHostOverRelay(CLIENT_OBSERVES);
  }

  private void joinHostOverRelay(final Map<String, String> playersToNodes) throws IOException {
    ClientSetting.useWebsocketTransport.setValue(true);
    relay = new GameRelayServer(0);
    relay.start();
    final var hostMessenger =
        new WebsocketServerMessenger(
            GameRelayServer.createLocalhostConnectionUri(relay.getPort()),
            WebsocketTransport.GAME_ID,
            "host");
    joinHost(hostMessenger, relay.getPort(), playersToNodes);
  }

  private void joinHost(
      final IServerMessenger hostMessenger,
      final int port,
      final Map<String, String> playersToNodes) {
    host = new Messengers(hostMessenger);
    ServerModel.registerMessageHandlers(host);
    IGameModifiedChannel.registerHandlers(host, gameData);
    when(startupRemote.getPlayerListing()).thenReturn(listing(playersToNodes));
    host.registerRemote(startupRemote, ServerModel.SERVER_REMOTE_NAME);
    host.registerRemote((IServerReady) readyClients::release, ClientModel.CLIENT_READY_CHANNEL);

    when(ui.promptForClientProps(any()))
        .thenReturn(
            Optional.of(
                ClientModel.ClientProps.builder()
                    .host("localhost")
                    .port(port)
                    .name("client")
                    .build()));
    when(launchAction.createChatModel(any(), any())).thenReturn(mock(ChatModel.class));
    final Player russians = mock(Player.class);
    when(russians.getName()).thenReturn("Russians");
    when(russians.getGamePlayer()).thenReturn(gameData.getPlayerList().getPlayerId("Russians"));
    final PlayerTypes.Type clientType = mock(PlayerTypes.Type.class);
    when(clientType.newPlayerWithName("Russians")).thenReturn(russians);
    client =
        new ClientModel(new GameSelectorModel(), ui, launchAction, () -> {}, () -> {}, clientType);
    assertThat(client.createClientMessenger()).isTrue();
  }

  private void hostStartsGame() throws Exception {
    hostStartsGame(gameData.toBytes(), Map.of());
  }

  private void hostStartsGame(final byte[] game, final Map<String, INode> players)
      throws Exception {
    sendGame(game, players);
    assertThat(readyClients.tryAcquire(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)).isTrue();
    final ArgumentCaptor<IGame> startedGame = ArgumentCaptor.forClass(IGame.class);
    verify(launchAction).startGame(any(), startedGame.capture(), any(), any());
    clientGame = startedGame.getValue();
  }

  private void hostPlaysCurrentStep() {
    final GameStep step = gameData.getSequence().getStep();
    gameChannel()
        .stepChanged(
            step.getName(),
            step.getDelegate().getName(),
            step.getPlayerId(),
            1,
            step.getDisplayName(),
            false);
  }

  private void hostEndsGame() {
    gameChannel().shutDown();
    // The host pauses between the two messages, which the client handles on different threads
    await().until(clientGame::isGameOver);
    sendToClients(new IClientChannel.GameResetMessage());
    // The client handles the messages of one channel in order
    sendToClients(
        new IClientChannel.PlayerListingChangedMessage(listing(Map.of("Russians", "nobody"))));
    await().until(() -> client.getPlayerToNodesMapping().containsValue("nobody"));
  }

  private PlayerListing listing(final Map<String, String> playersToNodes) {
    return new PlayerListing(
        playersToNodes, Map.of(), Map.of(), "minimap", "1", hostMapName, Set.of(), Map.of());
  }

  private IGameModifiedChannel gameChannel() {
    return new GameModifiedMessages(host, gameData);
  }

  private void sendToClients(final GameMessage message) {
    host.sendChannelMessage(IClientChannel.CHANNEL_NAME, message);
  }
}
