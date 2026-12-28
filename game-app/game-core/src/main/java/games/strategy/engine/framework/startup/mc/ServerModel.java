package games.strategy.engine.framework.startup.mc;

import static com.google.common.base.Preconditions.checkNotNull;
import static games.strategy.engine.framework.CliProperties.LOBBY_URI;
import static games.strategy.engine.framework.CliProperties.SERVER_PASSWORD;
import static games.strategy.engine.framework.CliProperties.TRIPLEA_NAME;
import static games.strategy.engine.framework.CliProperties.TRIPLEA_PORT;
import static games.strategy.engine.framework.CliProperties.TRIPLEA_SERVER;

import com.google.common.base.Preconditions;
import com.google.common.collect.ImmutableMap;
import games.strategy.engine.chat.ChatController;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.properties.GameProperties;
import games.strategy.engine.data.properties.IEditableProperty;
import games.strategy.engine.framework.GameObjectStreamFactory;
import games.strategy.engine.framework.GameRunner;
import games.strategy.engine.framework.GameState;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.message.PlayerListing;
import games.strategy.engine.framework.relay.RelayGame;
import games.strategy.engine.framework.startup.LobbyWatcherThread;
import games.strategy.engine.framework.startup.launcher.IServerReady;
import games.strategy.engine.framework.startup.launcher.LaunchAction;
import games.strategy.engine.framework.startup.launcher.ServerLauncher;
import games.strategy.engine.framework.startup.mc.messages.ModeratorMessage;
import games.strategy.engine.framework.startup.ui.InGameLobbyWatcherWrapper;
import games.strategy.engine.framework.startup.ui.PlayerTypes;
import games.strategy.engine.framework.startup.ui.panels.main.game.selector.GameSelectorModel;
import games.strategy.engine.message.MessageContext;
import games.strategy.engine.message.OneRequestAtATime;
import games.strategy.engine.message.RemoteName;
import games.strategy.net.CouldNotLogInException;
import games.strategy.net.IConnectionChangeListener;
import games.strategy.net.INode;
import games.strategy.net.IServerMessenger;
import games.strategy.net.Messengers;
import games.strategy.net.ServerMessenger;
import games.strategy.net.websocket.transport.WebsocketServerMessenger;
import games.strategy.net.websocket.transport.WebsocketTransport;
import games.strategy.triplea.settings.ClientSetting;
import java.io.IOException;
import java.net.BindException;
import java.net.InetAddress;
import java.net.URI;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Observable;
import java.util.Observer;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NonNls;
import org.triplea.domain.data.ApiKey;
import org.triplea.game.chat.ChatModel;
import org.triplea.game.server.GameRelayServer;
import org.triplea.http.client.lobby.game.hosting.request.GameHostingClient;
import org.triplea.http.client.lobby.game.hosting.request.GameHostingResponse;
import org.triplea.http.client.lobby.web.socket.messages.envelopes.remote.actions.PlayerBannedMessage;
import org.triplea.http.client.lobby.web.socket.messages.envelopes.remote.actions.ShutdownServerMessage;
import org.triplea.http.client.web.socket.client.connections.GameToLobbyConnection;
import org.triplea.java.Interruptibles;
import org.triplea.java.IpAddressParser;
import org.triplea.java.ThreadRunner;
import org.triplea.java.concurrency.AsyncRunner;
import org.triplea.util.ExitStatus;

/** Represents a network-aware game server to which multiple clients may connect. */
@Slf4j
public class ServerModel extends Observable implements IConnectionChangeListener {
  public static final RemoteName SERVER_REMOTE_NAME =
      new RemoteName(
          "games.strategy.engine.framework.ui.ServerStartup.SERVER_REMOTE",
          IServerStartupRemote.class);

  @NonNls
  static final String CHAT_NAME = "games.strategy.engine.framework.ui.ServerStartup.CHAT_NAME";

  private final GameObjectStreamFactory objectStreamFactory = new GameObjectStreamFactory(null);
  private IServerMessenger serverMessenger;

  /** Set only when hosting with the websocket transport, but not on a relay server. */
  @Nullable private GameRelayServer gameRelayServer;

  private Messengers messengers;
  private GameData data;
  private Map<String, String> playersToNodeListing = new HashMap<>();
  private boolean playersToNodesMappingPersisted = false;
  private Map<String, Boolean> playersEnabledListing = new HashMap<>();
  private Collection<String> playersAllowedToBeDisabled = new HashSet<>();
  private Map<String, Collection<String>> playerNamesAndAlliancesInTurnOrder =
      new LinkedHashMap<>();
  private IRemoteModelListener remoteModelListener = IRemoteModelListener.NULL_LISTENER;
  private final GameSelectorModel gameSelectorModel;
  private final LaunchAction launchAction;
  @Getter private ChatModel chatModel;
  private ChatController chatController;
  private final Map<String, PlayerTypes.Type> localPlayerTypes = new HashMap<>();
  // while our server launcher is not null, delegate new/lost connections to it
  private volatile ServerLauncher serverLauncher;
  // clients that were ready for the start message before a launch, so they get the game with it
  private final Set<INode> clientsInRoom = ConcurrentHashMap.newKeySet();
  private CountDownLatch removeConnectionsLatch = null;

  private final Observer gameSelectorObserver = (observable, value) -> gameDataChanged();

  @Getter @Nullable private LobbyWatcherThread lobbyWatcherThread;
  @Nullable private GameToLobbyConnection gameToLobbyConnection;

  public ServerModel(final GameSelectorModel gameSelectorModel, final LaunchAction launchAction) {
    this.gameSelectorModel = Preconditions.checkNotNull(gameSelectorModel);
    this.launchAction = launchAction;
  }

  public boolean initialize() {
    this.gameSelectorModel.addObserver(gameSelectorObserver);
    return getServerProps().map(this::createServerMessenger).orElse(false);
  }

  static RemoteName getObserverWaitingToStartName(final INode node) {
    return new RemoteName(
        "games.strategy.engine.framework.startup.mc.ServerModel.OBSERVER" + node.getName(),
        IObserverWaitingToJoin.class);
  }

  public void cancel() {
    gameSelectorModel.deleteObserver(gameSelectorObserver);
    Optional.ofNullable(lobbyWatcherThread)
        .map(LobbyWatcherThread::getLobbyWatcher)
        .ifPresent(InGameLobbyWatcherWrapper::shutDown);
    Optional.ofNullable(chatController).ifPresent(ChatController::deactivate);
    Optional.ofNullable(messengers).ifPresent(Messengers::shutDown);
    Optional.ofNullable(chatModel).ifPresent(ChatModel::cancel);
    Optional.ofNullable(gameRelayServer).ifPresent(GameRelayServer::stop);
  }

  public void setRemoteModelListener(final @Nullable IRemoteModelListener listener) {
    remoteModelListener = Optional.ofNullable(listener).orElse(IRemoteModelListener.NULL_LISTENER);
  }

  public synchronized void setLocalPlayerType(final String player, final PlayerTypes.Type type) {
    localPlayerTypes.put(player, type);
  }

  /**
   * Persists the players mappings to re-use upon a game data change. Used to persist the previous
   * game's player setting for the game restart if a connection is lost.
   */
  public void persistPlayersToNodesMapping() {
    this.playersToNodesMappingPersisted = true;
  }

  private void gameDataChanged() {
    synchronized (this) {
      data = gameSelectorModel.getGameData();
      if (data != null) {
        updatePlayersOnGameDataChanged(data);
      }
      objectStreamFactory.setData(data);
      localPlayerTypes.clear();
    }
    notifyChannelPlayersChanged();
    remoteModelListener.playerListChanged();
  }

  private void updatePlayersOnGameDataChanged(final GameData data) {
    // If specified, keep the previous player data.
    if (playersToNodesMappingPersisted) {
      playersToNodesMappingPersisted = false;
      final Set<String> dataPlayers =
          data.getPlayerList().stream().map(GamePlayer::getName).collect(Collectors.toSet());
      // Sanity check that the list of countries matches.
      if (dataPlayers.equals(playersToNodeListing.keySet())) {
        // Don't regenerate the mappings, persist existing ones.
        return;
      }
      throw new IllegalStateException("Expected countries to match when persisting seatings");
    }

    // Reset setting based on game data.
    playersToNodeListing = new HashMap<>();
    playersEnabledListing = new HashMap<>();
    playersAllowedToBeDisabled = new HashSet<>(data.getPlayerList().getPlayersThatMayBeDisabled());
    playerNamesAndAlliancesInTurnOrder = new LinkedHashMap<>();
    for (final GamePlayer player : data.getPlayerList().getPlayers()) {
      final String name = player.getName();
      if (launchAction.shouldMinimizeExpensiveAiUse()) {
        if (player.getIsDisabled()) {
          playersToNodeListing.put(name, messengers.getLocalNode().getName());
          localPlayerTypes.put(name, PlayerTypes.WEAK_AI);
        } else {
          // we generally do not want a headless host bot to be doing any AI turns, since that
          // is taxing on the system
          playersToNodeListing.put(name, null);
        }
      } else {
        playersToNodeListing.put(name, messengers.getLocalNode().getName());
      }
      playerNamesAndAlliancesInTurnOrder.put(
          name, data.getAllianceTracker().getAlliancesPlayerIsIn(player));
      playersEnabledListing.put(name, !player.getIsDisabled());
    }
  }

  private Optional<ServerConnectionProps> getServerProps() {
    if (System.getProperty(TRIPLEA_SERVER, "false").equals("true") && GameState.notStarted()) {
      GameState.setStarted();
      final Optional<RelayGame> relayGame = RelayGame.readFromLobbyWindow();
      if (relayGame.isPresent()) {
        return relayGame.map(ServerConnectionProps::forRelayGame);
      }
      return Optional.of(
          ServerConnectionProps.builder()
              .name(checkNotNull(System.getProperty(TRIPLEA_NAME)))
              .port(Integer.parseInt(checkNotNull(System.getProperty(TRIPLEA_PORT))))
              .password(
                  Optional.ofNullable(System.getProperty(SERVER_PASSWORD))
                      .map(String::toCharArray)
                      .orElse(null))
              .build());
    }
    return launchAction.getFallbackConnection(this::cancel);
  }

  private boolean createServerMessenger(final ServerConnectionProps props) {
    try {
      this.serverMessenger = newServerMessenger(props);
      serverMessenger.addConnectionChangeListener(this);

      // moderator actions (eg: ban, disconnect)
      final IServerMessenger messenger = serverMessenger;
      messenger.addMessageListener(
          (msg, from) -> {
            // check that message is from a moderator
            if (msg instanceof ModeratorMessage moderatorMessage && messenger.isModerator(from)) {
              final String player = moderatorMessage.getPlayerName();
              if (moderatorMessage.isBan()) {
                messenger.banPlayer(player);
              } else if (moderatorMessage.isDisconnect()) {
                messenger.disconnectPlayer(player);
              } else if (moderatorMessage.isToggleMute()) {
                messenger
                    .toggleMute(player)
                    .ifPresent(
                        muted ->
                            chatController.announce(
                                player + (muted ? " was muted" : " can talk again")));
              }
            }
          });

      messengers = new Messengers(serverMessenger);
      registerMessageHandlers(messengers);
      messengers.registerRemote(
          launchAction.getStartupRemote(new DefaultServerModelView()), SERVER_REMOTE_NAME);

      if (serverMessenger instanceof ServerMessenger socketMessenger
          && System.getProperty(LOBBY_URI) != null) {
        gameToLobbyConnection = connectSocketGameToLobby(socketMessenger);
      } else if (props.getRelayGame() != null) {
        gameToLobbyConnection = connectRelayGameToLobby(props.getRelayGame());
      }
      if (gameToLobbyConnection != null) {
        lobbyWatcherThread =
            new LobbyWatcherThread(
                gameSelectorModel,
                serverMessenger,
                serverMessenger.isOnRelayServer()
                    ? this::handleRelayGameNotListed
                    : launchAction.createThreadMessaging());

        ExitStatus.addExitAction(this::cancel);
        gameToLobbyConnection.addMessageListener(
            ShutdownServerMessage.TYPE,
            shutdownServerMessage -> {
              if (shutdownServerMessage
                  .getGameId()
                  .equals(lobbyWatcherThread.getGameId().orElse(""))) {
                ExitStatus.SUCCESS.exit();
              }
            });

        lobbyWatcherThread.createLobbyWatcher(
            gameToLobbyConnection, !launchAction.shouldMinimizeExpensiveAiUse());
      }

      chatController = new ChatController(CHAT_NAME, messengers, serverMessenger);

      chatModel = launchAction.createChatModel(CHAT_NAME, messengers);

      serverMessenger.setAcceptNewConnections(true);
      gameDataChanged();
      return true;
    } catch (final CouldNotLogInException e) {
      launchAction.handleError(e.getMessage());
      cancel();
    } catch (final BindException e) {
      log.warn(
"""
Could not open network port, please close any other TripleA games you are
hosting or choose a different network port. If that is not the problem
then check your firewall rules.""",
          e);
      cancel();
    } catch (final IOException e) {
      log.error("Unable to create server socket.", e);
      cancel();
      if (GameRunner.headless()) {
        log.error("Failed to connect to lobby, shutting down.");
        ExitStatus.FAILURE.exit();
      }
    }
    return false;
  }

  private IServerMessenger newServerMessenger(final ServerConnectionProps props)
      throws IOException {
    final RelayGame relayGame = props.getRelayGame();
    if (relayGame != null) {
      final var messenger =
          new WebsocketServerMessenger(relayGame.relayUri(), relayGame.credentials());
      messenger.addErrorListener(this::handleRelayServerLost);
      return messenger;
    }
    // Players who join from the lobby expect sockets unless the game is on a relay server.
    return System.getProperty(LOBBY_URI) == null
            && ClientSetting.useWebsocketTransport.getValue().orElse(false)
        ? newInProcessRelayMessenger(props)
        : new ServerMessenger(props.getName(), props.getPort(), objectStreamFactory);
  }

  /** Hosts through a relay in this process, on the port that sockets would use. */
  private IServerMessenger newInProcessRelayMessenger(final ServerConnectionProps props)
      throws IOException {
    // The messenger joins the relay as it is constructed, so the relay must be running first.
    gameRelayServer = new GameRelayServer(props.getPort());
    gameRelayServer.start();
    // If the program just ended, the players would wait for the relay to come back
    ExitStatus.addExitAction(this::cancel);
    return new WebsocketServerMessenger(
        GameRelayServer.createLocalhostConnectionUri(gameRelayServer.getPort()),
        WebsocketTransport.GAME_ID,
        props.getName());
  }

  /** Registers the messages between the host and its clients while a game is set up. */
  public static void registerMessageHandlers(final Messengers messengers) {
    IServerStartupRemote.registerHandlers(messengers);
    IClientChannel.registerHandlers(messengers);
    IObserverWaitingToJoin.registerHandlers(messengers);
    IServerReady.registerHandlers(messengers);
  }

  private GameToLobbyConnection connectSocketGameToLobby(final ServerMessenger socketMessenger) {
    final URI lobbyUri = URI.create(System.getProperty(LOBBY_URI));
    final GameHostingResponse gameHostingResponse =
        GameHostingClient.newClient(lobbyUri).sendGameHostingRequest();
    final var connection =
        new GameToLobbyConnection(lobbyUri, gameHostingResponse, launchAction::handleError);
    socketMessenger.setGameToLobbyConnection(connection);
    connection.addMessageListener(
        PlayerBannedMessage.TYPE,
        bannedPlayerMessage -> {
          final InetAddress ip = IpAddressParser.fromString(bannedPlayerMessage.getIpAddress());
          socketMessenger.addLobbyBan(ip);
          new PlayerDisconnectAction(serverMessenger, this::cancel).accept(ip);
        });
    return connection;
  }

  /** The relay server hears of the lobby's bans itself. The host does not know any addresses. */
  private GameToLobbyConnection connectRelayGameToLobby(final RelayGame relayGame) {
    final RelayGame.Listing listing = checkNotNull(relayGame.listing());
    return GameToLobbyConnection.forRelayGame(
        listing.lobbyUri(),
        ApiKey.of(listing.hostApiKey()),
        relayGame.credentials().getPass().gameId(),
        launchAction::handleError);
  }

  private void handleRelayGameNotListed() {
    launchAction.handleError(I18n.text("setup.ServerModel.relayGameNotListed"));
  }

  /** The game is over for everyone else, so no one should try to join it. */
  private void handleRelayServerLost(final Throwable reason) {
    Optional.ofNullable(lobbyWatcherThread)
        .map(LobbyWatcherThread::getLobbyWatcher)
        .ifPresent(InGameLobbyWatcherWrapper::shutDown);
    launchAction.handleError(I18n.text("setup.ServerModel.relayLost", reason.getMessage()));
  }

  private PlayerListing getPlayerListingInternal() {
    synchronized (this) {
      if (data == null) {
        return new PlayerListing(
            new HashMap<>(),
            new HashMap<>(playersEnabledListing),
            getLocalPlayerTypes(),
            gameSelectorModel.getGameName(),
            gameSelectorModel.getGameRound(),
            null,
            new HashSet<>(playersAllowedToBeDisabled),
            new LinkedHashMap<>());
      }
      return new PlayerListing(
          new HashMap<>(playersToNodeListing),
          new HashMap<>(playersEnabledListing),
          getLocalPlayerTypes(),
          data.getGameName(),
          data.getSequence().getRound() + "",
          data.getMapName(),
          new HashSet<>(playersAllowedToBeDisabled),
          playerNamesAndAlliancesInTurnOrder);
    }
  }

  /**
   * Does nothing unless the condition holds for the name of the node that plays the country now,
   * which is null for a free country.
   */
  private void setPlayedBy(
      final @Nullable String nodeName, final String playerName, final Predicate<String> condition) {
    // synchronize to make sure two adds aren't executed at once
    synchronized (this) {
      if (!playersToNodeListing.containsKey(playerName)
          || !condition.test(playersToNodeListing.get(playerName))) {
        return;
      }
      playersToNodeListing.put(playerName, nodeName);
    }
    notifyChannelPlayersChanged();
    remoteModelListener.playersTakenChanged();
  }

  /**
   * Does nothing if the country may not be enabled or disabled (the map requires it, or it was
   * disabled when the game was loaded), or if nothing would change. On a bot, a country is free
   * once it has been enabled.
   */
  private void setPlayerEnabled(final String playerName, final boolean enabled) {
    synchronized (this) {
      if (!playersAllowedToBeDisabled.contains(playerName)
          || playersEnabledListing.get(playerName) == enabled) {
        return;
      }
      playersToNodeListing.put(playerName, messengers.getLocalNode().getName());
      playersEnabledListing.put(playerName, enabled);
      if (launchAction.shouldMinimizeExpensiveAiUse()) {
        // we do not want the host bot to actually play, so set to null if enabled,
        // and set to weak AI if disabled
        if (enabled) {
          playersToNodeListing.put(playerName, null);
        } else {
          localPlayerTypes.put(playerName, PlayerTypes.WEAK_AI);
        }
      }
    }
    notifyChannelPlayersChanged();
    remoteModelListener.playersTakenChanged();
  }

  public void setAllPlayersToNullNodes() {
    if (playersToNodeListing != null) {
      playersToNodeListing.replaceAll((key, value) -> null);
    }
  }

  private void notifyChannelPlayersChanged() {
    Optional.ofNullable(messengers)
        .ifPresent(
            messenger ->
                AsyncRunner.runAsync(
                        () ->
                            messenger.sendChannelMessage(
                                IClientChannel.CHANNEL_NAME,
                                new IClientChannel.PlayerListingChangedMessage(
                                    getPlayerListingInternal())))
                    .exceptionally(e -> log.warn("Network communication error", e)));
  }

  public void takePlayer(final String playerName) {
    setPlayedBy(messengers.getLocalNode().getName(), playerName, playedBy -> true);
  }

  public void releasePlayer(final String playerName) {
    setPlayedBy(null, playerName, playedBy -> true);
  }

  public void disablePlayer(final String playerName) {
    setPlayerEnabled(playerName, false);
  }

  public void enablePlayer(final String playerName) {
    setPlayerEnabled(playerName, true);
  }

  public IServerMessenger getMessenger() {
    return serverMessenger;
  }

  public synchronized Map<String, String> getPlayersToNodeListing() {
    return new HashMap<>(playersToNodeListing);
  }

  public synchronized Map<String, Boolean> getPlayersEnabledListing() {
    return new HashMap<>(playersEnabledListing);
  }

  public synchronized Collection<String> getPlayersAllowedToBeDisabled() {
    return new HashSet<>(playersAllowedToBeDisabled);
  }

  public synchronized Map<String, Collection<String>> getPlayerNamesAndAlliancesInTurnOrder() {
    return new LinkedHashMap<>(playerNamesAndAlliancesInTurnOrder);
  }

  @Override
  public void connectionAdded(final INode to) {
    notifyLobby(
        (lobbyConnection, gameId) -> lobbyConnection.playerJoined(gameId, to.getPlayerUserName()));
  }

  /**
   * If there is a connection to lobby, and we have established a lobby watcher, and that lobby
   * watcher has a game-id, then the provided parameter is executed passing to it as arguments the
   * lobby connection and game-id.
   */
  private void notifyLobby(
      final BiConsumer<GameToLobbyConnection, String> connectionAndGameIdAction) {
    if (gameToLobbyConnection != null && lobbyWatcherThread != null) {
      lobbyWatcherThread
          .getGameId()
          .ifPresent(
              gameId ->
                  ThreadRunner.runInNewThread(
                      () -> connectionAndGameIdAction.accept(gameToLobbyConnection, gameId)));
    }
  }

  @Override
  public void connectionRemoved(final INode node) {
    clientsInRoom.remove(node);
    notifyLobby(
        (lobbyConnection, gameId) -> lobbyConnection.playerLeft(gameId, node.getPlayerUserName()));
    if (removeConnectionsLatch != null) {
      Interruptibles.await(() -> removeConnectionsLatch.await(6, TimeUnit.SECONDS));
    }
    // will be handled elsewhere
    if (serverLauncher != null) {
      serverLauncher.connectionLost(node);
      return;
    }
    // we lost a node. Remove the player they play.
    for (final String player : getPlayersToNodeListing().keySet()) {
      setPlayedBy(null, player, node.getName()::equals);
    }
  }

  private void disallowRemoveConnections() {
    while (removeConnectionsLatch != null && removeConnectionsLatch.getCount() > 0) {
      removeConnectionsLatch.countDown();
    }
    removeConnectionsLatch = new CountDownLatch(1);
  }

  public void allowRemoveConnections() {
    while (removeConnectionsLatch != null && removeConnectionsLatch.getCount() > 0) {
      removeConnectionsLatch.countDown();
    }
    removeConnectionsLatch = null;
  }

  private Map<String, PlayerTypes.Type> getLocalPlayerTypes() {
    if (data == null) {
      return Map.of();
    }

    final Map<String, PlayerTypes.Type> localPlayerMappings = new HashMap<>();
    // local player default = humans (for bots = weak AI)
    final PlayerTypes.Type defaultLocalType = launchAction.getDefaultLocalPlayerType();
    for (final Map.Entry<String, String> entry : playersToNodeListing.entrySet()) {
      final String player = entry.getKey();
      final String playedBy = entry.getValue();
      if (playedBy != null && playedBy.equals(serverMessenger.getLocalNode().getName())) {
        localPlayerMappings.put(player, localPlayerTypes.getOrDefault(player, defaultLocalType));
      }
    }
    return ImmutableMap.copyOf(localPlayerMappings);
  }

  /**
   * Returns the game launcher or empty if all players are not assigned to a node (e.g. if a player
   * drops out before starting the game).
   */
  public Optional<ServerLauncher> getLauncher() {
    synchronized (this) {
      disallowRemoveConnections();
      final Set<INode> clients = new HashSet<>(serverMessenger.getNodes());
      clients.remove(serverMessenger.getLocalNode());
      final Map<String, INode> remotePlayers = new HashMap<>();
      for (final Entry<String, String> entry : playersToNodeListing.entrySet()) {
        final String playedBy = entry.getValue();
        if (playedBy == null) {
          return Optional.empty();
        }
        if (!playedBy.equals(serverMessenger.getLocalNode().getName())) {
          serverMessenger.getNodes().stream()
              .filter(node -> node.getName().equals(playedBy))
              .findAny()
              .ifPresent(node -> remotePlayers.put(entry.getKey(), node));
        }
      }

      final ServerLauncher serverLauncher =
          new ServerLauncher(
              clients,
              messengers,
              gameSelectorModel,
              getPlayerListingInternal(),
              remotePlayers,
              this,
              launchAction,
              Optional.ofNullable(lobbyWatcherThread)
                  .map(LobbyWatcherThread::getLobbyWatcher)
                  .orElse(null));

      return Optional.of(serverLauncher);
    }
  }

  public void newGame() {
    serverMessenger.setAcceptNewConnections(true);
    notifyChannelPlayersChanged();
    messengers.sendChannelMessage(
        IClientChannel.CHANNEL_NAME, new IClientChannel.GameResetMessage());
  }

  public void setServerLauncher(final ServerLauncher launcher) {
    serverLauncher = launcher;
  }

  class DefaultServerModelView implements IServerStartupRemote.ServerModelView {
    private final OneRequestAtATime joinRequests = new OneRequestAtATime();

    @Override
    public PlayerListing getPlayerListing() {
      final INode sender = MessageContext.getSender();
      if (serverLauncher == null && sender != null) {
        clientsInRoom.add(sender);
      }
      return getPlayerListingInternal();
    }

    @Override
    public void takePlayer(final String playerName) {
      getSenderName().ifPresent(name -> setPlayedBy(name, playerName, Objects::isNull));
    }

    @Override
    public void releasePlayer(final String playerName) {
      getSenderName().ifPresent(name -> setPlayedBy(null, playerName, name::equals));
    }

    /** The name under which the host knows the player who sent the current request. */
    private Optional<String> getSenderName() {
      final INode sender = MessageContext.getSender();
      return serverMessenger.getNodes().stream()
          .filter(node -> node.equals(sender))
          .map(INode::getName)
          .findAny();
    }

    @Override
    public void disablePlayer(final String playerName) {
      // we don't want the client's changing stuff for anyone but a bot
      setPlayerEnabled(playerName, false);
    }

    @Override
    public void enablePlayer(final String playerName) {
      // we don't want the client's changing stuff for anyone but a bot
      setPlayerEnabled(playerName, true);
    }

    /** If the game runs, the node gets it before this returns, or learns why it can't. */
    @Override
    public boolean isGameStarted(final INode newNode) {
      return joinRequests.answer(newNode, () -> addObserverIfGameStarted(newNode));
    }

    private boolean addObserverIfGameStarted(final INode newNode) {
      if (serverLauncher != null) {
        if (serverLauncher.isLaunching() && clientsInRoom.contains(newNode)) {
          return false;
        }
        final RemoteName remoteName = getObserverWaitingToStartName(newNode);
        serverLauncher.addObserver(
            IObserverWaitingToJoin.sendingTo(newNode, remoteName, messengers), newNode);
        return true;
      }
      return false;
    }

    @Override
    public byte[] getGameOptions() {
      if (data == null
          || data.getProperties() == null
          || data.getProperties().getEditableProperties() == null
          || data.getProperties().getEditableProperties().isEmpty()) {
        return new byte[0];
      }
      final List<IEditableProperty<?>> currentEditableProperties =
          data.getProperties().getEditableProperties();

      try {
        return GameProperties.writeEditableProperties(currentEditableProperties);
      } catch (final IOException e) {
        log.error("Failed to write game properties", e);
      }
      return new byte[0];
    }
  }
}
