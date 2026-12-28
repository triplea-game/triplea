package games.strategy.engine.framework.startup.mc;

import static com.google.common.base.Preconditions.checkNotNull;
import static games.strategy.engine.framework.CliProperties.TRIPLEA_CLIENT;
import static games.strategy.engine.framework.CliProperties.TRIPLEA_HOST;
import static games.strategy.engine.framework.CliProperties.TRIPLEA_NAME;
import static games.strategy.engine.framework.CliProperties.TRIPLEA_PORT;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.data.GameData;
import games.strategy.engine.framework.ClientGame;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameObjectStreamFactory;
import games.strategy.engine.framework.GameRunner;
import games.strategy.engine.framework.GameState;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.SavedMapException;
import games.strategy.engine.framework.UpdateNeededHandler;
import games.strategy.engine.framework.map.file.system.loader.InstalledMapsListing;
import games.strategy.engine.framework.message.PlayerListing;
import games.strategy.engine.framework.relay.NextHost;
import games.strategy.engine.framework.relay.RelayGame;
import games.strategy.engine.framework.startup.launcher.IServerReady;
import games.strategy.engine.framework.startup.launcher.LaunchAction;
import games.strategy.engine.framework.startup.launcher.MapNotFoundException;
import games.strategy.engine.framework.startup.login.ClientLogin;
import games.strategy.engine.framework.startup.ui.PlayerTypes;
import games.strategy.engine.framework.startup.ui.panels.main.game.selector.GameSelectorModel;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.wire.VoidAck;
import games.strategy.engine.player.Player;
import games.strategy.net.ClientMessengerFactory;
import games.strategy.net.CouldNotLogInException;
import games.strategy.net.IClientMessenger;
import games.strategy.net.IMessengerErrorListener;
import games.strategy.net.INode;
import games.strategy.net.Messengers;
import games.strategy.net.NetworkVersion;
import games.strategy.net.websocket.transport.WebsocketClientMessenger;
import games.strategy.triplea.settings.ClientSetting;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import lombok.Builder;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.triplea.game.chat.ChatModel;
import org.triplea.game.server.relay.RelayControl;
import org.triplea.java.ThreadRunner;
import org.triplea.java.concurrency.AsyncRunner;

/** Represents a network aware game client connecting to another game that is acting as a server. */
@Slf4j
public class ClientModel implements IMessengerErrorListener {

  public static final RemoteName CLIENT_READY_CHANNEL =
      new RemoteName(
          "games.strategy.engine.framework.startup.mc.ClientModel.CLIENT_READY_CHANNEL",
          IServerReady.class);
  private final GameObjectStreamFactory objectStreamFactory = new GameObjectStreamFactory(null);
  private final GameSelectorModel gameSelectorModel;
  private final ClientModelUi ui;
  private final LaunchAction launchAction;
  private final PlayerTypes.Type clientType;
  private IRemoteModelListener listener = IRemoteModelListener.NULL_LISTENER;
  private Messengers messengers;
  private IClientMessenger messenger;
  @Getter private ChatModel chatModel;
  private ClientGame game;
  private boolean hostIsHeadlessBot = false;
  // we set the game data to be null, since we are a client game, and the game data lives on the
  // server
  // however, if we cancel, we want to restore the old game data.
  private GameData gameDataOnStartup;
  private Map<String, String> playersToNodes = new HashMap<>();
  private final IObserverWaitingToJoin observerWaitingToJoin =
      new IObserverWaitingToJoin() {
        @Override
        public void joinGame(final byte[] gameData, final Map<String, INode> players) {
          messengers.unregisterRemote(
              ServerModel.getObserverWaitingToStartName(messenger.getLocalNode()));
          startGame(gameData, players, true);
        }

        @Override
        public void cannotJoinGame(final String reason) {
          ui.showCannotJoinGame(reason);
        }
      };
  private Map<String, Boolean> playersEnabledListing = new HashMap<>();
  private Collection<String> playersAllowedToBeDisabled = new HashSet<>();
  private Map<String, Collection<String>> playerNamesAndAlliancesInTurnOrder =
      new LinkedHashMap<>();
  @Nullable private String mapName;
  private boolean isMapMissing = false;

  /** Set while this client has yet to ask for the running game, because the map is missing. */
  private final AtomicBoolean isJoinWaitingForMap = new AtomicBoolean(false);

  private final IClientChannel channelListener =
      new IClientChannel() {
        @Override
        public void playerListingChanged(final PlayerListing listing) {
          internalPlayerListingChanged(listing);
        }

        @Override
        public void gameReset() {
          // The game that this client waited for is over, and the next one comes with its launch
          isJoinWaitingForMap.set(false);
          objectStreamFactory.setData(null);
          showMainFrame.run();
          // A bot saves the game itself, and its players go on from that
          if (game != null && !hostIsHeadlessBot && game.isWorthSaving()) {
            ui.offerToSave(game);
          }
        }

        @Override
        public void doneSelectingPlayers(final byte[] gameData, final Map<String, INode> players) {
          startGame(gameData, players, false);
        }
      };

  private final Runnable showMainFrame;
  private final Runnable clientLeftGame;

  public ClientModel(
      final GameSelectorModel gameSelectorModel,
      final ClientModelUi ui,
      final LaunchAction launchAction,
      final Runnable showMainFrame,
      final Runnable clientLeftGame,
      final PlayerTypes.Type clientType) {
    this.launchAction = launchAction;
    this.ui = ui;
    this.gameSelectorModel = gameSelectorModel;
    this.showMainFrame = showMainFrame;
    this.clientType = clientType;
    this.clientLeftGame = clientLeftGame;
  }

  public void setRemoteModelListener(@Nonnull final IRemoteModelListener listener) {
    this.listener = checkNotNull(listener);
    AsyncRunner.runAsync(() -> internalPlayerListingChanged(getServerStartup().getPlayerListing()))
        .exceptionally(e -> log.warn("Network communication error", e));
  }

  private Optional<ClientProps> getProps() {
    if (System.getProperty(TRIPLEA_CLIENT, "false").equals("true") && GameState.notStarted()) {
      GameState.setStarted();
      final Optional<RelayGame> relayGame = RelayGame.readFromLobbyWindow();
      if (relayGame.isPresent()) {
        return relayGame.map(ClientProps::forRelayGame);
      }
      final ClientProps props =
          ClientProps.builder()
              .host(checkNotNull(System.getProperty(TRIPLEA_HOST)))
              .name(checkNotNull(System.getProperty(TRIPLEA_NAME)))
              .port(Integer.parseInt(checkNotNull(System.getProperty(TRIPLEA_PORT))))
              .socketGameFromLobby(true)
              .build();
      return Optional.of(props);
    }
    // load in the saved name!
    final String playername = ClientSetting.playerName.getValueOrThrow();
    return ui.promptForClientProps(playername);
  }

  /** Tells the player who has to update, us or the host. */
  @VisibleForTesting
  void showOtherNetworkVersion(final int hostVersion) {
    if (hostVersion > NetworkVersion.CURRENT) {
      UpdateNeededHandler.handle(I18n.text("setup.ClientModel.hostIsNewer"));
    } else {
      ui.showLoginFailed(I18n.text("setup.ClientModel.hostIsOutdated"));
    }
  }

  /**
   * Factory method to create and connect a client messenger to server, returns false if not
   * connected (user messaging will be handled by this method). Method returns true if successfully
   * connected.
   */
  public boolean createClientMessenger() {
    gameDataOnStartup = gameSelectorModel.getGameData();
    gameSelectorModel.setCanSelect(false);
    // load in the saved name!
    final ClientProps props = getProps().orElse(null);
    if (props == null) {
      return false;
    }
    ClientSetting.playerName.setValueAndFlush(props.getName());
    final int port = props.getPort();
    if (port >= 65_536 || port <= 0) {
      ui.showInvalidPort(port);
      return false;
    }
    final ClientLogin login = new ClientLogin(ui);
    try {
      messenger = ClientMessengerFactory.newClientMessenger(props, objectStreamFactory, login);
    } catch (final CouldNotLogInException e) {
      if (login.getHostNetworkVersion() == NetworkVersion.CURRENT) {
        ui.showLoginFailed(e.getMessage());
      } else {
        showOtherNetworkVersion(login.getHostNetworkVersion());
      }
      return false;
    } catch (final Exception ioe) {
      log.info("Error connecting to host", ioe);
      ui.showConnectionError(ioe.getMessage());
      return false;
    }
    if (login.getHostNetworkVersion() != NetworkVersion.CURRENT) {
      // A host from before these versions were checked lets everyone in.
      messenger.shutDown();
      showOtherNetworkVersion(login.getHostNetworkVersion());
      return false;
    }
    this.messengers = new Messengers(messenger);
    ServerModel.registerMessageHandlers(messengers);
    // After the messengers, which release callers that wait for the host: the UI thread can be one,
    // and this listener waits for that thread.
    messenger.addErrorListener(this);
    messengers.registerChannelSubscriber(channelListener, IClientChannel.CHANNEL_NAME);

    chatModel = launchAction.createChatModel(ServerModel.CHAT_NAME, messengers);
    if (getIsServerHeadlessTest()) {
      gameSelectorModel.setClientModelForHostBots(this);
      ui.showHostBotWelcome(chatModel);
    }
    messengers.registerRemote(
        observerWaitingToJoin, ServerModel.getObserverWaitingToStartName(messenger.getLocalNode()));
    // save this, it will be cleared later
    gameDataOnStartup = gameSelectorModel.getGameData();
    final IServerStartupRemote serverStartup = getServerStartup();
    final PlayerListing players = serverStartup.getPlayerListing();
    internalPlayerListingChanged(players);
    getMissingMap()
        .ifPresentOrElse(
            missingMap -> {
              isJoinWaitingForMap.set(true);
              ui.offerMapDownload(missingMap, this::mapInstalled);
            },
            this::joinGameIfStarted);
    gameSelectorModel.setIsHostHeadlessBot(hostIsHeadlessBot);
    return true;
  }

  /** If the host's game is running, the host answers by sending it to this client. */
  private void joinGameIfStarted() {
    if (!getServerStartup().isGameStarted(messenger.getLocalNode())) {
      messengers.unregisterRemote(
          ServerModel.getObserverWaitingToStartName(messenger.getLocalNode()));
    }
  }

  /** Call this once a map that was missing is installed. Returns without waiting for the host. */
  public void mapInstalled() {
    AsyncRunner.runAsync(this::checkMapAgain)
        .exceptionally(e -> log.warn("Network communication error", e));
  }

  private void checkMapAgain() {
    if (!messenger.isConnected()) {
      return;
    }
    final String mapToCheck;
    synchronized (this) {
      mapToCheck = mapName;
    }
    final boolean isStillMissing = isMissing(mapToCheck);
    synchronized (this) {
      // The host can pick another map meanwhile
      if (Objects.equals(mapToCheck, mapName)) {
        isMapMissing = isStillMissing;
      }
    }
    listener.playerListChanged();
    if (getMissingMap().isEmpty() && isJoinWaitingForMap.compareAndSet(true, false)) {
      joinGameIfStarted();
    }
  }

  private static boolean isMissing(@Nullable final String mapName) {
    return mapName != null && InstalledMapsListing.searchAllMapsForMapName(mapName).isEmpty();
  }

  /** The map of the host's game, if it is not installed on this computer. */
  public synchronized Optional<String> getMissingMap() {
    return isMapMissing ? Optional.ofNullable(mapName) : Optional.empty();
  }

  public IServerStartupRemote getServerStartup() {
    return new ServerStartupMessages(messengers);
  }

  /** Resets stats and nulls out references, keeps chat alive. */
  public void cancel() {
    gameSelectorModel.setGameData(gameDataOnStartup);
    gameSelectorModel.setCanSelect(true);
    if (messenger != null) {
      messenger.shutDown();
      messenger.removeErrorListener(this);
      objectStreamFactory.setData(null);
      if (chatModel != null) {
        chatModel.cancel();
      }
      hostIsHeadlessBot = false;
      gameSelectorModel.setIsHostHeadlessBot(false);
      gameSelectorModel.setClientModelForHostBots(null);
    }
  }

  private void startGame(
      final byte[] gameData, final Map<String, INode> players, final boolean gameRunning) {
    isJoinWaitingForMap.set(false);
    ui.showGameLoading();
    try {
      startGameInNewThread(gameData, players, gameRunning);
    } catch (final RuntimeException e) {
      ui.hideGameLoading();
      throw e;
    }
  }

  private void startGameInNewThread(
      final byte[] gameData, final Map<String, INode> players, final boolean gameRunning) {
    final GameData data;
    try {
      // this normally takes a couple seconds, but can take up to 60 seconds for a huge game
      data =
          messengers.sendsJson()
              ? GameDataManager.loadTextGame(gameData)
              : GameDataManager.loadGame(new ByteArrayInputStream(gameData)).orElse(null);
    } catch (final IOException e) {
      log.info("Could not load the game that the host sent", e);
      ui.hideGameLoading();
      ui.showCannotJoinGame(explainNotLoaded(e));
      return;
    }
    if (data == null) {
      ui.hideGameLoading();
      return;
    }
    objectStreamFactory.setData(data);
    final Map<String, PlayerTypes.Type> playerMapping =
        playersToNodes.entrySet().stream()
            .filter(e -> e.getValue() != null)
            .filter(e -> e.getValue().equals(messenger.getLocalNode().getName()))
            .collect(Collectors.toMap(Map.Entry::getKey, e -> clientType));
    final Set<Player> playerSet = data.getGameLoader().newPlayers(playerMapping);
    game = new ClientGame(data, playerSet, players, messengers);
    ui.hideMainFrame();
    ThreadRunner.runInNewThread(
        () -> {
          try {
            // game will be null if we loose the connection
            if (game != null) {
              try {
                data.getGameLoader().startGame(game, playerSet, launchAction, chatModel.getChat());
              } catch (final MapNotFoundException e) {
                // The thrower prompts the user to download the map.
                leaveGameThatFailedToStart();
                return;
              } catch (final Exception e) {
                log.error("Failed to start Game", e);
                leaveGameThatFailedToStart();
                return;
              }
            }
            if (!gameRunning) {
              notifyServerReady(
                  () ->
                      messengers.invokeRemoteMessage(
                          CLIENT_READY_CHANNEL,
                          new IServerReady.ClientReadyRequest(),
                          VoidAck.TYPE));
            }
          } finally {
            ui.hideGameLoading();
          }
        });
  }

  private static String explainNotLoaded(final IOException e) {
    if (e instanceof SavedMapException problem) {
      return switch (problem.getProblem()) {
        case NOT_INSTALLED -> I18n.text("setup.ClientModel.mapNotInstalled", problem.getMapName());
        case OTHER_VERSION, DOES_NOT_FIT ->
            I18n.text("setup.ClientModel.mapOtherVersion", problem.getMapName());
        case OTHER_ENGINE -> I18n.text("setup.ClientModel.otherEngine");
      };
    }
    return I18n.text("setup.ClientModel.gameNotLoaded");
  }

  private void leaveGameThatFailedToStart() {
    // The loading window is always on top and would cover the dialog that explains the failure.
    ui.hideGameLoading();
    game.shutDown();
    messenger.shutDown();
    // an ugly hack, we need a better way to get the main frame
    clientLeftGame.run();
  }

  /**
   * Tells the host that this client has loaded the game. A connection lost meanwhile is not an
   * error here because {@link #messengerInvalid} already tells the user about it.
   */
  @VisibleForTesting
  static void notifyServerReady(final Runnable clientReady) {
    try {
      clientReady.run();
    } catch (final RuntimeException e) {
      if (!(e.getCause() instanceof IOException)) {
        throw e;
      }
      log.info("Connection to host lost while starting the game", e);
    }
  }

  public void takePlayer(final String playerName) {
    AsyncRunner.runAsync(() -> getServerStartup().takePlayer(messenger.getLocalNode(), playerName))
        .exceptionally(e -> log.warn("Network communication error", e));
  }

  public void releasePlayer(final String playerName) {
    AsyncRunner.runAsync(
            () -> getServerStartup().releasePlayer(messenger.getLocalNode(), playerName))
        .exceptionally(e -> log.warn("Network communication error", e));
  }

  public void disablePlayer(final String playerName) {
    AsyncRunner.runAsync(() -> getServerStartup().disablePlayer(playerName))
        .exceptionally(e -> log.warn("Network communication error", e));
  }

  public void enablePlayer(final String playerName) {
    AsyncRunner.runAsync(() -> getServerStartup().enablePlayer(playerName))
        .exceptionally(e -> log.warn("Network communication error", e));
  }

  private void internalPlayerListingChanged(final PlayerListing listing) {
    gameSelectorModel.clearDataButKeepGameInfo(listing.getGameName(), listing.getGameRound());
    final String newMapName = listing.getMapName();
    final boolean isKnownToBeInstalled;
    synchronized (this) {
      isKnownToBeInstalled = !isMapMissing && Objects.equals(newMapName, mapName);
    }
    // Reads the files of all installed maps, so not for each country that a player takes
    final boolean isNewMapMissing = !isKnownToBeInstalled && isMissing(newMapName);
    synchronized (this) {
      mapName = newMapName;
      isMapMissing = isNewMapMissing;
      playersToNodes = listing.getPlayerToNodeListing();
      playersEnabledListing = listing.getPlayersEnabledListing();
      playersAllowedToBeDisabled = listing.getPlayersAllowedToBeDisabled();
      playerNamesAndAlliancesInTurnOrder = listing.getPlayerNamesAndAlliancesInTurnOrder();
    }
    listener.playerListChanged();
    if (isJoinWaitingForMap.get() && !isNewMapMissing) {
      // The player got the map in another way, or the host changed to one that is installed
      mapInstalled();
    }
  }

  /** Local player name, eg: US, to remote node (player physical name, eg: "bob) mapping. */
  public synchronized Map<String, String> getPlayerToNodesMapping() {
    return new HashMap<>(playersToNodes);
  }

  /** Returns a map of player node name -> enabled. */
  public synchronized Map<String, Boolean> getPlayersEnabledListing() {
    return new HashMap<>(playersEnabledListing);
  }

  /** Returns the set of players that can be disabled. */
  public synchronized Collection<String> getPlayersAllowedToBeDisabled() {
    return new HashSet<>(playersAllowedToBeDisabled);
  }

  public synchronized Map<String, Collection<String>> getPlayerNamesAndAlliancesInTurnOrder() {
    return new LinkedHashMap<>(playerNamesAndAlliancesInTurnOrder);
  }

  public IClientMessenger getClientMessenger() {
    return messenger;
  }

  @Override
  public void messengerInvalid(final Throwable reason) {
    // The self chat disconnect notification is simply so we have an on-screen notification of the
    // disconnect.
    // In case for example there are many game windows open, it may not be clear which game
    // disconnected.
    if (chatModel != null) {
      Optional.ofNullable(chatModel.getChat())
          .ifPresent(chat -> chat.sendMessage("*** Was Disconnected ***"));
    }
    if (messenger instanceof WebsocketClientMessenger relayMessenger) {
      // Only a relay says why, in words for players.
      if (!RelayControl.HOST_LEFT.equals(reason.getMessage())
          || !goOnWithNextHost(relayMessenger, game)) {
        ui.showConnectionLost(reason.getMessage());
      }
    } else {
      ui.showConnectionLost("");
    }
  }

  /**
   * Leaves it to the lobby window to host the game again, or to join its next host, and ends this
   * process.
   *
   * @return Whether that worked, and the player wanted it.
   */
  private boolean goOnWithNextHost(
      final WebsocketClientMessenger relayMessenger, @Nullable final ClientGame lostGame) {
    final Path nextHostFile = NextHost.findFile().orElse(null);
    if (nextHostFile == null
        || lostGame == null
        || lostGame.isGameOver()
        || !lostGame.isWorthSaving()) {
      return false;
    }
    final INode lostHost = relayMessenger.getServerNode();
    final Set<INode> remainingPlayers = new HashSet<>(relayMessenger.currentNodes());
    remainingPlayers.remove(lostHost);
    final INode nextHost = lostGame.findNextHost(remainingPlayers).orElse(null);
    if (nextHost == null
        || !ui.askToGoOnWithNextHost(
            lostHost.getName(),
            nextHost.getName(),
            nextHost.equals(relayMessenger.getLocalNode()))) {
      return false;
    }
    try {
      // Every player does, in case the next host doesn't open the game after all
      final Path save = launchAction.getAutoSaveFile();
      Files.createDirectories(save.getParent());
      lostGame.saveGame(save);
      ClientSetting.defaultGameUri.setValueAndFlush(save.toUri().toString());
      new NextHost(nextHost.getName(), lostGame.getData().getGameName()).writeTo(nextHostFile);
    } catch (final IOException | RuntimeException e) {
      log.error("Could not go on with the game", e);
      return false;
    }
    ui.endProgram();
    return true;
  }

  private boolean getIsServerHeadlessTest() {
    // Bots host over sockets only
    hostIsHeadlessBot = !messengers.sendsJson() && getServerStartup().getIsServerHeadless();
    return hostIsHeadlessBot;
  }

  public boolean getIsServerHeadlessCached() {
    return hostIsHeadlessBot;
  }

  /** Simple data object for which host we are connecting to and with which name. */
  @Getter
  @Builder
  public static class ClientProps {
    @Nonnull private Integer port;
    @Nonnull private String name;
    @Nonnull private String host;

    /** Whether the game is from the lobby but not on a relay server; its host then uses sockets. */
    private boolean socketGameFromLobby;

    /** Set to join a game on a relay server. The host and the port are not used then. */
    @Nullable private RelayGame relayGame;

    private static ClientProps forRelayGame(final RelayGame relayGame) {
      return ClientProps.builder()
          .host(relayGame.relayUri().getHost())
          .port(GameRunner.PORT)
          .name(relayGame.credentials().getPass().playerName())
          .relayGame(relayGame)
          .build();
    }
  }
}
