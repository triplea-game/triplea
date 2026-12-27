package games.strategy.engine.framework.startup.mc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.framework.GameModifiedMessages;
import games.strategy.engine.framework.GameObjectStreamFactory;
import games.strategy.engine.framework.IGame;
import games.strategy.engine.framework.IGameModifiedChannel;
import games.strategy.engine.framework.message.PlayerListing;
import games.strategy.engine.framework.startup.launcher.IServerReady;
import games.strategy.engine.framework.startup.launcher.LaunchAction;
import games.strategy.engine.framework.startup.ui.PlayerTypes;
import games.strategy.engine.framework.startup.ui.panels.main.game.selector.GameSelectorModel;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.player.Player;
import games.strategy.net.Messengers;
import games.strategy.net.ServerMessenger;
import games.strategy.triplea.delegate.EndRoundDelegate;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.triplea.game.chat.ChatModel;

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

  private Messengers host;
  private ClientModel client;
  private IGame clientGame;

  @AfterEach
  void disconnect() {
    client.cancel();
    host.shutDown();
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

  private void joinHost(final Map<String, String> playersToNodes) throws IOException {
    final ServerMessenger hostMessenger =
        new ServerMessenger("host", 0, new GameObjectStreamFactory(gameData));
    hostMessenger.setAcceptNewConnections(true);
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
                    .port(hostMessenger.getLocalNode().getPort())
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
    sendToClients(new IClientChannel.DoneSelectingPlayersMessage(gameData.toBytes(), Map.of()));
    assertThat(readyClients.tryAcquire(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)).isTrue();
    final ArgumentCaptor<IGame> game = ArgumentCaptor.forClass(IGame.class);
    verify(launchAction).startGame(any(), game.capture(), any(), any());
    clientGame = game.getValue();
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

  private static PlayerListing listing(final Map<String, String> playersToNodes) {
    return new PlayerListing(
        playersToNodes, Map.of(), Map.of(), "minimap", "1", Set.of(), Map.of());
  }

  private IGameModifiedChannel gameChannel() {
    return new GameModifiedMessages(host, gameData);
  }

  private void sendToClients(final GameMessage message) {
    host.sendChannelMessage(IClientChannel.CHANNEL_NAME, message);
  }
}
