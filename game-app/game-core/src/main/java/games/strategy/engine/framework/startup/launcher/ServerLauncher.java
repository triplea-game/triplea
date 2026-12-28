package games.strategy.engine.framework.startup.launcher;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.ServerGame;
import games.strategy.engine.framework.message.PlayerListing;
import games.strategy.engine.framework.startup.mc.ClientModel;
import games.strategy.engine.framework.startup.mc.IClientChannel;
import games.strategy.engine.framework.startup.mc.IObserverWaitingToJoin;
import games.strategy.engine.framework.startup.mc.ServerModel;
import games.strategy.engine.framework.startup.ui.InGameLobbyWatcherWrapper;
import games.strategy.engine.framework.startup.ui.PlayerTypes;
import games.strategy.engine.framework.startup.ui.panels.main.game.selector.GameSelectorModel;
import games.strategy.engine.message.ConnectionLostException;
import games.strategy.engine.message.MessageContext;
import games.strategy.engine.message.MessengerException;
import games.strategy.engine.player.Player;
import games.strategy.engine.random.CryptoRandomSource;
import games.strategy.net.INode;
import games.strategy.net.Messengers;
import games.strategy.triplea.UrlConstants;
import games.strategy.triplea.settings.ClientSetting;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nullable;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.triplea.java.Interruptibles;
import org.triplea.java.ThreadRunner;
import org.triplea.lobby.common.GameDescription;

/** Implementation of {@link ILauncher} for a headed or headless network server game. */
@Slf4j
public class ServerLauncher implements ILauncher {
  private final GameData gameData;
  private final GameSelectorModel gameSelectorModel;
  private final LaunchAction launchAction;
  private final Set<INode> clients;
  private final Messengers messengers;
  private final PlayerListing playerListing;
  private final Map<String, INode> remotePlayers;
  private final ServerModel serverModel;
  private ServerGame serverGame;
  private ServerReady serverReady;
  private final CountDownLatch errorLatch = new CountDownLatch(1);
  @Getter private volatile boolean isLaunching = true;
  private volatile boolean abortLaunch = false;
  private volatile boolean gameStopped = false;
  // a list of observers that tried to join the game during startup
  // we need to track these, because when we lose connections to them we can ignore the connection
  // lost
  private final List<INode> observersThatTriedToJoinDuringStartup =
      Collections.synchronizedList(new ArrayList<>());
  @Nullable private final InGameLobbyWatcherWrapper inGameLobbyWatcher;

  public ServerLauncher(
      final Set<INode> clients,
      final Messengers messengers,
      final GameSelectorModel gameSelectorModel,
      final PlayerListing playerListing,
      final Map<String, INode> remotePlayers,
      final ServerModel serverModel,
      final LaunchAction launchAction,
      @Nullable final InGameLobbyWatcherWrapper inGameLobbyWatcher) {
    this.gameSelectorModel = gameSelectorModel;
    this.launchAction = launchAction;
    this.clients = clients;
    this.messengers = messengers;
    this.playerListing = playerListing;
    this.remotePlayers = remotePlayers;
    this.serverModel = serverModel;
    this.gameData = gameSelectorModel.getGameData();
    this.inGameLobbyWatcher = inGameLobbyWatcher;
  }

  private boolean testShouldWeAbort() {
    if (abortLaunch || gameData == null || serverModel == null) {
      return true;
    }

    final Map<String, String> players = serverModel.getPlayersToNodeListing();
    return players == null
        || players.isEmpty()
        || players.containsValue(null)
        || (serverGame != null
            && serverGame.getPlayerManager() != null
            && serverGame.getPlayerManager().isEmpty());
  }

  @Override
  public void launch() {
    try {
      loadGame();
    } catch (final IOException e) {
      launchAction.handleError(e.getMessage());
      abortLaunch = true;
    } catch (final Exception e) {
      log.error("Error when loading game", e);
      abortLaunch = true;
    }
    ThreadRunner.runInNewThread(this::launchInternal);
  }

  /**
   * Loads the game here and on the computers of the other players.
   *
   * @throws IOException if the game can't be sent, with a message for the host.
   */
  private void loadGame() throws IOException {
    try {
      // the order of this stuff does matter
      serverModel.setServerLauncher(this);
      serverReady = new ServerReady(clients);
      if (inGameLobbyWatcher != null) {
        inGameLobbyWatcher.setGameStatus(GameDescription.GameStatus.LAUNCHING, null);
      }
      serverModel.allowRemoveConnections();
      log.info("Game Status: Launching");
      messengers.registerRemote(serverReady, ClientModel.CLIENT_READY_CHANNEL);
      playerListing.doPreGameStartDataModifications(gameData);
      abortLaunch = testShouldWeAbort();
      final byte[] gameDataAsBytes =
          messengers.sendsJson()
              ? GameDataManager.copyAsTextOnly(gameData).get()
              : gameData.toBytes();
      final Set<Player> localPlayerSet =
          gameData
              .getGameLoader()
              .newPlayers(
                  playerListing.getLocalPlayerTypeMap(
                      new PlayerTypes(launchAction.getPlayerTypes())));

      serverGame =
          new ServerGame(
              gameData,
              localPlayerSet,
              remotePlayers,
              messengers,
              launchAction,
              inGameLobbyWatcher);
      launchAction.onLaunch(serverGame);
      // tell the clients to start, later we will wait for them to all signal that they are ready.
      messengers.sendChannelMessage(
          IClientChannel.CHANNEL_NAME,
          new IClientChannel.DoneSelectingPlayersMessage(
              gameDataAsBytes, serverGame.getPlayerManager().getPlayerMapping()));

      final boolean useSecureRandomSource = !remotePlayers.isEmpty();
      if (useSecureRandomSource) {
        // server game.
        // try to find an opponent to be the other side of the crypto random source.
        final GamePlayer remotePlayer =
            serverGame.getPlayerManager().getRemoteOpponent(messengers.getLocalNode(), gameData);
        final CryptoRandomSource randomSource = new CryptoRandomSource(remotePlayer, serverGame);
        serverGame.setRandomSource(randomSource);
      }
      try {
        gameData
            .getGameLoader()
            .startGame(
                serverGame, localPlayerSet, launchAction, serverModel.getChatModel().getChat());
      } catch (final Exception e) {
        log.error("Failed to launch", e);
        abortLaunch = true;
      }
      log.info(
          "Game Successfully Loaded. " + (abortLaunch ? "Aborting Launch." : "Starting Game."));
      if (abortLaunch) {
        serverReady.countDownAll();
      }
      if (!serverReady.await(
          ClientSetting.serverStartGameSyncWaitTime.getValueOrThrow(), TimeUnit.SECONDS)) {
        log.warn("Aborting launch - waiting for clients to be ready timed out!");
        abortLaunch = true;
      }
    } finally {
      messengers.unregisterRemote(ClientModel.CLIENT_READY_CHANNEL);
      if (inGameLobbyWatcher != null) {
        inGameLobbyWatcher.setGameStatus(GameDescription.GameStatus.IN_PROGRESS, serverGame);
      }
      log.info("Game Status: In Progress");
    }
  }

  private void launchInternal() {
    try {
      isLaunching = false;
      abortLaunch = testShouldWeAbort();
      if (!abortLaunch) {
        log.info("Launching game - starting game delegates.");
        serverGame.startGame();
      } else {
        log.info("Aborting game launch");
        stopGame();
      }
    } catch (final RuntimeException e) {
      log.info("Exception while launching", e);

      // no-op, this is a simple player disconnect, no need to scare the user with some giant stack
      // trace
      final var cause = e.getCause();
      if (!(cause instanceof ConnectionLostException)) {
        if (cause instanceof MessengerException) {
          // we lost a connection
          // wait for the connection handler to notice, and shut us down
          Interruptibles.await(
              () -> {
                if (!abortLaunch
                    && !errorLatch.await(
                        ClientSetting.serverObserverJoinWaitTime.getValueOrThrow(),
                        TimeUnit.SECONDS)) {
                  log.warn("Waiting on error latch timed out!");
                }
              });
          stopGame();
        } else {
          final String errorMessage =
              "Unrecognized error occurred. If this is a repeatable error, "
                  + "please make a copy of this save game and report to:\n"
                  + UrlConstants.GITHUB_ISSUES;
          log.error(errorMessage, e);
          stopGame();
        }
      }
    }
    // having an oddball issue with the zip stream being closed while parsing to load default game.
    // might be
    // caused by closing of stream while unloading map resources.
    Interruptibles.sleep(200);
    // either game ended, or aborted, or a player left or disconnected
    launchAction.handleGameInterruption(gameSelectorModel, serverModel);
    serverModel.setServerLauncher(null);
    serverModel.newGame();
    launchAction.onGameInterrupt();
    if (inGameLobbyWatcher != null) {
      log.info("Game Status: Waiting For Players");
      inGameLobbyWatcher.setGameStatus(GameDescription.GameStatus.WAITING_FOR_PLAYERS, null);
    }
  }

  public void addObserver(final IObserverWaitingToJoin observer, final INode newNode) {
    if (isLaunching) {
      observersThatTriedToJoinDuringStartup.add(newNode);
      observer.cannotJoinGame("Game is launching, try again soon");
      return;
    }
    serverGame.addObserver(observer, newNode);
  }

  /**
   * Invoked when the connection to the specified node has been lost. Updates the game state
   * appropriately depending on the role of the player associated with the specified node. For
   * example, a disconnected participant will cause the game to be stopped, while a disconnected
   * observer will have no effect.
   */
  public void connectionLost(final INode droppedNode) {
    if (isLaunching) {
      // this is expected, we told the observer he couldn't join, so now we lose the connection
      if (observersThatTriedToJoinDuringStartup.remove(droppedNode)) {
        serverReady.stopWaitingFor(droppedNode);
        return;
      }
      if (isLateObserver(droppedNode)) {
        return;
      }
      // a player has dropped out, abort
      abortLaunch = true;
      serverReady.countDownAll();
      return;
    }
    // if we lose a connection to a player, shut down the game (after saving) and go back to the
    // main screen
    if (serverGame.getPlayerManager().isPlaying(droppedNode)) {
      if (serverGame.isGameSequenceRunning()) {
        saveAndEndGame(droppedNode);
        // Release any countries played by the player that dropped. The other seating assignments
        // are preserved for the game lobby that will be shown.
        for (final String countryName : serverGame.getPlayerManager().getPlayedBy(droppedNode)) {
          serverModel.releasePlayer(countryName);
        }
        serverModel.persistPlayersToNodesMapping();
      } else {
        stopGame();
      }
      // if the game already exited do to a networking error we need to let them continue
      errorLatch.countDown();
    }
  }

  /** Whether the node connected after the launch began, so that the game starts without it. */
  private boolean isLateObserver(final INode node) {
    return !clients.contains(node)
        && !serverModel.getPlayersToNodeListing().containsValue(node.getName());
  }

  private void stopGame() {
    if (!gameStopped) {
      gameStopped = true;
      if (serverGame != null) {
        serverGame.stopGame();
      }
    }
  }

  private void saveAndEndGame(final INode node) {
    // a hack, if headless save to the auto save to avoid polluting our save games folder with a
    // million saves
    final Path f = launchAction.getAutoSaveFile();
    String message =
        I18n.text("setup.ServerLauncher.connectionLost", node.getName(), f.getFileName());
    try {
      serverGame.saveGame(f);
      ClientSetting.defaultGameUri.setValueAndFlush(f.toUri().toString());
    } catch (final Exception e) {
      log.error("Failed to save game: " + f.toAbsolutePath(), e);
      message = I18n.text("setup.ServerLauncher.connectionLost.notSaved", node.getName());
    }

    stopGame();

    launchAction.onEnd(message);
  }

  static class ServerReady implements IServerReady {
    private final CountDownLatch latch;
    private final Set<INode> awaitedClients = ConcurrentHashMap.newKeySet();

    /** Waits for these clients only. Another one can connect while the game is being sent. */
    ServerReady(final Set<INode> clients) {
      awaitedClients.addAll(clients);
      latch = new CountDownLatch(clients.size());
    }

    @Override
    public void clientReady() {
      stopWaitingFor(MessageContext.getSender());
    }

    void stopWaitingFor(final INode client) {
      if (awaitedClients.remove(client)) {
        latch.countDown();
      }
    }

    void countDownAll() {
      while (latch.getCount() > 0) {
        latch.countDown();
      }
    }

    public boolean await(final long timeout, final TimeUnit timeUnit) {
      return Interruptibles.await(() -> latch.await(timeout, timeUnit));
    }
  }
}
