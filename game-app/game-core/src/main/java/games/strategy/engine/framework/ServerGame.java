package games.strategy.engine.framework;

import static com.google.common.base.Preconditions.checkNotNull;
import static games.strategy.triplea.Constants.EDIT_MODE;

import games.strategy.engine.GameOverException;
import games.strategy.engine.data.Change;
import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GameDataEvent;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameSequence;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.PlayerManager;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.delegate.AutoSave;
import games.strategy.engine.delegate.DefaultDelegateBridge;
import games.strategy.engine.delegate.DelegateExecutionManager;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.delegate.IPersistentDelegate;
import games.strategy.engine.framework.save.game.GameDataWriter;
import games.strategy.engine.framework.startup.launcher.LaunchAction;
import games.strategy.engine.framework.startup.mc.IObserverWaitingToJoin;
import games.strategy.engine.framework.startup.ui.InGameLobbyWatcherWrapper;
import games.strategy.engine.history.DelegateHistoryWriter;
import games.strategy.engine.history.Event;
import games.strategy.engine.history.EventChild;
import games.strategy.engine.history.HistoryNode;
import games.strategy.engine.history.HistoryWriter;
import games.strategy.engine.history.Step;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.MessageContext;
import games.strategy.engine.message.MessengerException;
import games.strategy.engine.message.OneRequestAtATime;
import games.strategy.engine.message.RemoteFailureException;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.json.OpenTurn;
import games.strategy.engine.message.wire.EntityRef;
import games.strategy.engine.message.wire.VoidAck;
import games.strategy.engine.player.Player;
import games.strategy.engine.random.IRandomSource;
import games.strategy.engine.random.IRemoteRandom;
import games.strategy.engine.random.PlainRandomSource;
import games.strategy.engine.random.RandomStats;
import games.strategy.net.INode;
import games.strategy.net.Messengers;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.EditDelegate;
import games.strategy.triplea.settings.ClientSetting;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nullable;
import javax.swing.tree.TreeNode;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NonNls;
import org.triplea.java.Interruptibles;
import org.triplea.java.ThreadRunner;
import org.triplea.java.function.ThrowingSupplier;
import org.triplea.util.ExitStatus;

/** Implementation of {@link IGame} for a network server node. */
@Slf4j
public class ServerGame extends AbstractGame {
  @NonNls
  public static final String GAME_HAS_BEEN_SAVED_PROPERTY =
      "games.strategy.engine.framework.ServerGame.GameHasBeenSaved";

  static final RemoteName SERVER_REMOTE =
      new RemoteName(
          "games.strategy.engine.framework.ServerGame.SERVER_REMOTE", IServerRemote.class);

  private final RandomStats randomStats;
  private IRandomSource randomSource = new PlainRandomSource();
  private @Nullable IRandomSource delegateRandomSource;
  private final DelegateExecutionManager delegateExecutionManager = new DelegateExecutionManager();
  @Nullable @Getter private final InGameLobbyWatcherWrapper inGameLobbyWatcher;
  private boolean needToInitialize = true;
  private final LaunchAction launchAction;
  @Setter private boolean delegateAutosavesEnabled = true;

  /**
   * When the delegate execution is stopped, we countdown on this latch to prevent the
   * startgame(...) method from returning.
   */
  private final CountDownLatch delegateExecutionStoppedLatch = new CountDownLatch(1);

  /** Has the delegate signaled that delegate execution should stop. */
  private volatile boolean delegateExecutionStopped = false;

  // If true, setting delegateExecutionStopped to true will stop the game (return from startGame()).
  @Setter private boolean stopGameOnDelegateExecutionStop = false;

  public ServerGame(
      final GameData data,
      final Set<Player> localPlayers,
      final Map<String, INode> remotePlayerMapping,
      final Messengers messengers,
      final LaunchAction launchAction) {
    this(data, localPlayers, remotePlayerMapping, messengers, launchAction, null);
  }

  public ServerGame(
      final GameData data,
      final Set<Player> localPlayers,
      final Map<String, INode> remotePlayerMapping,
      final Messengers messengers,
      final LaunchAction launchAction,
      @Nullable final InGameLobbyWatcherWrapper inGameLobbyWatcher) {
    super(data, localPlayers, remotePlayerMapping, messengers);
    this.launchAction = launchAction;
    this.inGameLobbyWatcher = inGameLobbyWatcher;
    // Keep a ref to the history writer. This not only makes the calls below more concise, but also
    // prevents a need to grab the lock on gameData (as its history object can get reset temporarily
    // during game cloning operations for the battle calculator, e.g. by AIs).
    final HistoryWriter historyWriter = gameData.getHistory().getHistoryWriter();
    gameModifiedChannel =
        new IGameModifiedChannel() {
          @Override
          public void gameDataChanged(final Change change) {
            assertCorrectCaller();
            gameData.performChange(change);
            historyWriter.addChange(change);
          }

          private void assertCorrectCaller() {
            if (!MessageContext.getSender().equals(getMessengers().getServerNode())) {
              throw new IllegalStateException("Only server can change game data");
            }
          }

          @Override
          public void startHistoryEvent(final String event, final Object renderingData) {
            startHistoryEvent(event);
            if (renderingData != null) {
              setRenderingData(renderingData);
            }
          }

          @Override
          public void startHistoryEvent(final String event) {
            assertCorrectCaller();
            historyWriter.startEvent(event);
          }

          @Override
          public void addChildToEvent(final String text, final Object renderingData) {
            assertCorrectCaller();
            historyWriter.addChildToEvent(new EventChild(text, renderingData));
          }

          void setRenderingData(final Object renderingData) {
            assertCorrectCaller();
            historyWriter.setRenderingData(renderingData);
          }

          @Override
          public void stepChanged(
              final String stepName,
              final String delegateName,
              final GamePlayer player,
              final int round,
              final String displayName,
              final boolean loadedFromSavedGame) {
            assertCorrectCaller();
            if (loadedFromSavedGame) {
              return;
            }
            historyWriter.startNextStep(stepName, delegateName, player, displayName);
          }

          // nothing to do, we call this
          @Override
          public void shutDown() {}
        };
    messengers.registerChannelSubscriber(gameModifiedChannel, IGame.GAME_MODIFICATION_CHANNEL);
    setupDelegateMessaging(data);
    randomStats = new RandomStats(messengers);
    // Import dice stats from history if there is any (e.g. loading a saved game).
    importDiceStats((HistoryNode) gameData.getHistory().getRoot());
    final OneRequestAtATime savedGameRequests = new OneRequestAtATime();
    final IServerRemote serverRemote =
        () ->
            savedGameRequests.answer(
                MessageContext.getSender(),
                () -> {
                  try {
                    return copyForOtherNode().get();
                  } catch (final IOException e) {
                    throw new IllegalStateException(e.getMessage(), e);
                  }
                });
    messengers.registerRemote(serverRemote, SERVER_REMOTE);
  }

  /** Returns what writes the copy. The game only has to stand still until this returns. */
  private ThrowingSupplier<byte[], IOException> copyForOtherNode() throws IOException {
    if (messengers.sendsJson()) {
      return GameDataWriter.copyAsTextOnly(gameData, delegateExecutionManager);
    }
    final byte[] bytes = GameDataWriter.writeToBytes(gameData, delegateExecutionManager);
    return () -> bytes;
  }

  private void importDiceStats(final HistoryNode node) {
    if (node instanceof EventChild childNode) {
      if (childNode.getRenderingData() instanceof DiceRoll diceRoll) {
        final String playerName =
            diceRoll.getPlayerName() == null
                ? DiceRoll.getPlayerNameFromAnnotation(childNode.getTitle())
                : diceRoll.getPlayerName();
        final GamePlayer gamePlayer = gameData.getPlayerList().getPlayerId(playerName);

        final int[] rolls = new int[diceRoll.size()];
        for (int i = 0; i < rolls.length; i++) {
          rolls[i] = diceRoll.getDie(i).getValue();
        }
        randomStats.addRandom(rolls, gamePlayer, RandomStats.DiceType.COMBAT);
      }
    }

    for (int i = 0; i < node.getChildCount(); i++) {
      importDiceStats((HistoryNode) node.getChildAt(i));
    }
  }

  /**
   * Adds a new observer (non-participant) node to this server game. The game only stops while its
   * state is copied. Changes made while the observer downloads and loads that copy are held, and
   * sent once the observer is ready for them.
   */
  public void addObserver(final IObserverWaitingToJoin observer, final INode newNode) {
    final ThrowingSupplier<byte[], IOException> copy;
    try {
      if (!delegateExecutionManager.blockDelegateExecution(2000)) {
        observer.cannotJoinGame("Could not block delegate execution");
        return;
      }
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      observer.cannotJoinGame(e.getMessage());
      return;
    }
    try {
      messengers.holdBroadcasts(IGame.GAME_MODIFICATION_CHANNEL, newNode);
      copy = copyForOtherNode();
    } catch (final Exception e) {
      log.error("Failed to join game", e);
      messengers.discardHeldBroadcasts(IGame.GAME_MODIFICATION_CHANNEL, newNode);
      observer.cannotJoinGame(e.getMessage());
      return;
    } finally {
      delegateExecutionManager.resumeDelegateExecution();
    }
    sendGameToObserver(copy, observer, newNode);
  }

  private void sendGameToObserver(
      final ThrowingSupplier<byte[], IOException> game,
      final IObserverWaitingToJoin observer,
      final INode newNode) {
    final CountDownLatch waitOnObserver = new CountDownLatch(1);
    ThreadRunner.runInNewThread(
        () -> {
          try {
            observer.joinGame(game.get(), playerManager.getPlayerMapping());
          } catch (final IOException e) {
            log.info("Could not send the game to {}", newNode.getName(), e);
            observer.cannotJoinGame(e.getMessage());
          } catch (final Exception e) {
            if (e.getCause() instanceof MessengerException
                || e.getCause() instanceof RemoteFailureException) {
              // The observer's node failed. An error would show a dialog to this player.
              log.info("{} failed to join the game", newNode.getName(), e);
            } else {
              log.error("Failed to join game", e);
            }
          } finally {
            // An observer that loaded the game has subscribed by now
            messengers.discardHeldBroadcasts(IGame.GAME_MODIFICATION_CHANNEL, newNode);
            waitOnObserver.countDown();
          }
        });
    try {
      if (!waitOnObserver.await(
          ClientSetting.serverObserverJoinWaitTime.getValueOrThrow(), TimeUnit.SECONDS)) {
        observer.cannotJoinGame("Taking too long to join.");
      }
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      observer.cannotJoinGame(e.getMessage());
    }
  }

  private void setupDelegateMessaging(final GameData data) {
    for (final IDelegate delegate : data.getDelegates()) {
      addDelegateMessenger(delegate);
    }
  }

  public void addDelegateMessenger(final IDelegate delegate) {
    final Class<? extends IRemote> remoteType = delegate.getRemoteType();
    // if its null then it shouldn't be added as an IRemote
    if (remoteType == null) {
      return;
    }
    final Object wrappedDelegate =
        delegateExecutionManager.newInboundImplementation(
            delegate, new Class<?>[] {delegate.getRemoteType()});
    final RemoteName descriptor = getRemoteName(delegate);
    messengers.registerSingleThreadedRemote(wrappedDelegate, descriptor);
  }

  public static RemoteName getRemoteName(final IDelegate delegate) {
    return new RemoteName(
        "games.strategy.engine.framework.ServerGame.DELEGATE_REMOTE." + delegate.getName(),
        delegate.getRemoteType());
  }

  public static RemoteName getRemoteName(final GamePlayer gamePlayer) {
    return new RemoteName(
        "games.strategy.engine.framework.ServerGame.PLAYER_REMOTE." + gamePlayer.getName(),
        Player.class);
  }

  public static RemoteName getRemoteRandomName(final GamePlayer gamePlayer) {
    return new RemoteName(
        "games.strategy.engine.framework.ServerGame.PLAYER_RANDOM_REMOTE" + gamePlayer.getName(),
        IRemoteRandom.class);
  }

  private GameStep getCurrentStep() {
    return gameData.getSequence().getStep();
  }

  /** Starts the game in a new thread. */
  public void startGame() {
    try {
      setUpGameForRunningSteps();
      while (!isGameOver) {
        runNextStep();
      }
    } catch (final GameOverException e) {
      if (!isGameOver) {
        log.error("GameOverException raised, but game is not over", e);
      }
    }
  }

  public void setUpGameForRunningSteps() {
    // we don't want to notify that the step has been saved when reloading a saved game, since
    // in fact the step hasn't changed, we are just resuming where we left off
    final boolean gameHasBeenSaved =
        gameData.getProperties().get(GAME_HAS_BEEN_SAVED_PROPERTY, false);
    if (!gameHasBeenSaved) {
      gameData.getProperties().set(GAME_HAS_BEEN_SAVED_PROPERTY, Boolean.TRUE);
    }
    startPersistentDelegates();
    if (gameHasBeenSaved) {
      runStep(true);
    }
  }

  public void runNextStep() {
    if (delegateExecutionStopped) {
      if (stopGameOnDelegateExecutionStop) {
        stopGame();
      } else {
        // the delegate has told us to stop stepping through game steps
        // don't let this method return, as this method returning signals that the game is over.
        Interruptibles.await(delegateExecutionStoppedLatch);
      }
    } else {
      runStep(false);
    }
  }

  /**
   * Stops the game on this server node, subsequently stopping all client nodes. This server node
   * will then be shut down.
   */
  public void stopGame() {
    if (isGameOver) {
      log.warn("Game previously stopped, cannot stop again.");
      return;
    }

    isGameOver = true;
    GameData.setCurrent(null);
    delegateExecutionStoppedLatch.countDown();
    // tell the players (especially the AI's) that the game is stopping, so stop doing stuff.
    for (final Player player : gamePlayers.values()) {
      // not sure whether to put this before or after we delegate execution block, but definitely
      // before the game loader shutdown
      player.stopGame();
    }
    // block delegate execution to prevent outbound messages to the players while we shut down.
    try {
      if (!delegateExecutionManager.blockDelegateExecution(16_000)) {
        log.warn("Could not stop delegate execution.");
        // Try one more time
        if (!delegateExecutionManager.blockDelegateExecution(16_000)) {
          log.error("Exiting...");
          ExitStatus.FAILURE.exit();
        }
      }
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    // shutdown
    try {
      delegateExecutionManager.setGameOver();
      getGameModifiedBroadcaster().shutDown();
      randomStats.shutDown();
      messengers.unregisterChannelSubscriber(gameModifiedChannel, IGame.GAME_MODIFICATION_CHANNEL);
      messengers.unregisterRemote(SERVER_REMOTE);
      vault.shutDown();
      for (final Player gp : gamePlayers.values()) {
        messengers.unregisterRemote(getRemoteName(gp.getGamePlayer()));
      }
      for (final IDelegate delegate : gameData.getDelegates()) {
        final Class<? extends IRemote> remoteType = delegate.getRemoteType();
        // if its null then it shouldnt be added as an IRemote
        if (remoteType == null) {
          continue;
        }
        messengers.unregisterRemote(getRemoteName(delegate));
      }
    } catch (final RuntimeException e) {
      log.error("Failed to shut down server game", e);
    } finally {
      delegateExecutionManager.resumeDelegateExecution();
    }
    gameData.getGameLoader().shutDown();
    // if this is a bot, shut down the bot. We will rely on systemctl to restart the bot
    // instance. This restart will help us pick up any new maps and/or new bot versions.
    if (GameRunner.headless() && GameRunner.exitOnEndGame()) {
      if (inGameLobbyWatcher != null) {
        inGameLobbyWatcher.shutDown();
      }
      ExitStatus.SUCCESS.exit();
    }
  }

  private void autoSaveBefore(final IDelegate delegate) {
    autoSave(launchAction.getAutoSaveFileUtils().getBeforeStepAutoSaveFile(delegate.getName()));
  }

  /** Saves the game, and lets it go on as soon as possible, also if that fails. */
  private void autoSave(final Path file) {
    createParentFolder(file);
    try {
      GameDataWriter.startWritingToFile(gameData, delegateExecutionManager, file);
    } catch (final IOException e) {
      log.error("Failed to save game to file: " + file.toAbsolutePath(), e);
    }
  }

  @Override
  public void saveGame(final Path file) throws IOException {
    checkNotNull(file);
    createParentFolder(file);
    GameDataWriter.writeToFile(gameData, delegateExecutionManager, file);
  }

  private static void createParentFolder(final Path file) {
    final Path parentDir = file.getParent();
    if (!Files.exists(parentDir)) {
      try {
        Files.createDirectories(parentDir);
      } catch (final IOException e) {
        log.error(
            "Failed to create save game directory (or one of its ancestors): "
                + parentDir.toAbsolutePath(),
            e);
      }
    }
  }

  @Override
  public void saveGameForOtherPlayers(final Path file) throws IOException {
    Files.write(file, GameDataWriter.writeToBytes(gameData, delegateExecutionManager));
  }

  private void runStep(final boolean stepIsRestoredFromSavedGame) {
    if (getCurrentStep().hasReachedMaxRunCount()) {
      gameData.getSequence().next();
      return;
    }
    if (isGameOver) {
      return;
    }
    final GameStep currentStep = gameData.getSequence().getStep();
    final IDelegate currentDelegate = currentStep.getDelegate();
    if (!stepIsRestoredFromSavedGame && shouldAutoSaveBeforeStart(currentDelegate)) {
      autoSaveBefore(currentDelegate);
    }
    startStep(stepIsRestoredFromSavedGame);
    if (!stepIsRestoredFromSavedGame && shouldAutoSaveAfterStart(currentDelegate)) {
      autoSaveBefore(currentDelegate);
    }
    if (isGameOver) {
      return;
    }
    waitForPlayerToFinishStep();
    if (isGameOver) {
      return;
    }
    // save after the step has advanced otherwise, the delegate will execute again.
    boolean isMoveStep = GameStep.isMoveStepName(currentStep.getName());
    if (isMoveStep && shouldAutoSaveAfterEnd(currentDelegate)) {
      autoSaveAfter(currentStep.getName());
    }
    endStep();
    if (isGameOver) {
      return;
    }
    turnOffEditModeBeforeAiTurn();
    if (gameData.getSequence().next()) {
      gameData.getHistory().getHistoryWriter().startNextRound(gameData.getSequence().getRound());
      autoSave(
          gameData.getSequence().getRound() % 2 == 0
              ? launchAction.getAutoSaveFileUtils().getEvenRoundAutoSaveFile()
              : launchAction.getAutoSaveFileUtils().getOddRoundAutoSaveFile());
    }
    if (!isMoveStep && shouldAutoSaveAfterEnd(currentDelegate)) {
      autoSaveAfter(currentDelegate);
    }
  }

  private boolean shouldAutoSaveBeforeStart(IDelegate delegate) {
    return delegateAutosavesEnabled
        && delegate.getClass().isAnnotationPresent(AutoSave.class)
        && delegate.getClass().getAnnotation(AutoSave.class).beforeStepStart();
  }

  private boolean shouldAutoSaveAfterStart(IDelegate delegate) {
    return delegateAutosavesEnabled
        && delegate.getClass().isAnnotationPresent(AutoSave.class)
        && delegate.getClass().getAnnotation(AutoSave.class).afterStepStart();
  }

  private boolean shouldAutoSaveAfterEnd(IDelegate delegate) {
    return delegateAutosavesEnabled
        && delegate.getClass().isAnnotationPresent(AutoSave.class)
        && delegate.getClass().getAnnotation(AutoSave.class).afterStepEnd();
  }

  private void autoSaveAfter(final String stepName) {
    final var saveUtils = launchAction.getAutoSaveFileUtils();
    autoSave(saveUtils.getAfterStepAutoSaveFile(saveUtils.getAutoSaveStepName(stepName)));
  }

  private void autoSaveAfter(final IDelegate delegate) {
    final String typeName = delegate.getClass().getTypeName();
    final String stepName =
        typeName.substring(typeName.lastIndexOf('.') + 1).replaceFirst("Delegate$", "");
    autoSave(launchAction.getAutoSaveFileUtils().getAfterStepAutoSaveFile(stepName));
  }

  private void endStep() {
    delegateExecutionManager.enterDelegateExecution();
    try {
      getCurrentStep().getDelegate().end();
    } finally {
      delegateExecutionManager.leaveDelegateExecution();
    }
    getCurrentStep().incrementRunCount();
  }

  /** Prevents infinite round combats, which an AI would fight in edit mode. */
  private void turnOffEditModeBeforeAiTurn() {
    if (!EditDelegate.getEditMode(gameData.getProperties())) {
      return;
    }
    final GameSequence sequence = gameData.getSequence();
    final GamePlayer nextPlayer =
        sequence.getStep((sequence.getStepIndex() + 1) % sequence.size()).getPlayerId();
    if (nextPlayer == null
        || !nextPlayer.isAi()
        || nextPlayer.equals(getCurrentStep().getPlayerId())) {
      return;
    }
    // A joining observer's copy of the game must have all of this or none of it
    delegateExecutionManager.enterDelegateExecution();
    try {
      getGameModifiedBroadcaster()
          .startHistoryEvent("Turning off Edit Mode when switching to AI player");
      addChange(ChangeFactory.setProperty(EDIT_MODE, false, gameData));
    } finally {
      delegateExecutionManager.leaveDelegateExecution();
    }
  }

  private void startPersistentDelegates() {
    for (final IDelegate delegate : gameData.getDelegates()) {
      if (!(delegate instanceof IPersistentDelegate)) {
        continue;
      }
      if (delegateRandomSource == null) {
        delegateRandomSource =
            (IRandomSource)
                delegateExecutionManager.newOutboundImplementation(
                    randomSource, new Class<?>[] {IRandomSource.class});
      }
      final DefaultDelegateBridge bridge =
          new DefaultDelegateBridge(
              gameData,
              this,
              new DelegateHistoryWriter(messengers, gameData),
              randomStats,
              delegateExecutionManager,
              delegateRandomSource);
      delegateExecutionManager.enterDelegateExecution();
      try {
        delegate.setDelegateBridgeAndPlayer(bridge);
        delegate.start();
      } finally {
        delegateExecutionManager.leaveDelegateExecution();
      }
    }
  }

  private void startStep(final boolean stepIsRestoredFromSavedGame) {
    // dont save if we just loaded
    if (delegateRandomSource == null) {
      delegateRandomSource =
          (IRandomSource)
              delegateExecutionManager.newOutboundImplementation(
                  randomSource, new Class<?>[] {IRandomSource.class});
    }
    final DefaultDelegateBridge bridge =
        new DefaultDelegateBridge(
            gameData,
            this,
            new DelegateHistoryWriter(messengers, gameData),
            randomStats,
            delegateExecutionManager,
            delegateRandomSource);
    // do any initialization of game data for all players here (not based on a delegate, and should
    // not be)
    // we cannot do this the very first run through, because there are no history nodes yet. We
    // should do after first node is created.
    if (needToInitialize) {
      addPlayerTypesToGameData(gamePlayers.values(), playerManager, bridge);
    }
    notifyGameStepChanged(stepIsRestoredFromSavedGame && isCurrentStepInHistory());
    delegateExecutionManager.enterDelegateExecution();
    try {
      turnOffEditModeForAi(bridge);
      final IDelegate delegate = getCurrentStep().getDelegate();
      delegate.setDelegateBridgeAndPlayer(bridge);
      delegate.start();
    } finally {
      delegateExecutionManager.leaveDelegateExecution();
    }
  }

  /** An AI player would fight battles without end. */
  private void turnOffEditModeForAi(final IDelegateBridge bridge) {
    final GamePlayer player = getCurrentStep().getPlayerId();
    if (player != null && player.isAi() && EditDelegate.getEditMode(gameData.getProperties())) {
      bridge.getHistoryWriter().startEvent("Turning off Edit Mode when switching to AI player");
      bridge.addChange(ChangeFactory.setProperty(EDIT_MODE, false, gameData));
    }
  }

  private void waitForPlayerToFinishStep() {
    final GamePlayer gamePlayer = getCurrentStep().getPlayerId();
    // no player specified for the given step
    if (gamePlayer == null) {
      return;
    }
    if (!getCurrentStep().getDelegate().delegateCurrentlyRequiresUserInput()) {
      return;
    }
    final Player player = gamePlayers.get(gamePlayer);
    if (player != null) {
      // a local player
      player.start(getCurrentStep().getName());
    } else {
      // a remote player
      final INode destination = playerManager.getNode(gamePlayer.getName());
      final OpenTurn turn = messengers.openTurn(destination, getDelegatesOfCurrentStep());
      try {
        messengers.invokeRemoteMessage(
            destination,
            ClientGame.getRemoteStepAdvancerName(destination),
            new IGameStepAdvancer.StartPlayerStepRequest(
                getCurrentStep().getName(), EntityRef.of(gamePlayer)),
            VoidAck.TYPE);
      } finally {
        turn.close();
      }
      turn.awaitRunningCalls(() -> isGameOver);
    }
  }

  /** Some autosaves are made between two steps, when the history doesn't have the next one yet. */
  private boolean isCurrentStepInHistory() {
    TreeNode node = gameData.getHistory().getLastNode();
    while (node != null && !(node instanceof Step)) {
      node = node.getParent();
    }
    final GameStep currentStep = getCurrentStep();
    return node instanceof Step lastStep
        && lastStep.getStepName().equals(currentStep.getName())
        && lastStep.getPlayerId().equals(Optional.ofNullable(currentStep.getPlayerId()));
  }

  /** The delegate of the step, and those that take part in every step, eg: the edit delegate. */
  private List<RemoteName> getDelegatesOfCurrentStep() {
    final IDelegate currentDelegate = getCurrentStep().getDelegate();
    return gameData.getDelegates().stream()
        .filter(
            delegate -> delegate.equals(currentDelegate) || delegate instanceof IPersistentDelegate)
        .filter(delegate -> delegate.getRemoteType() != null)
        .map(ServerGame::getRemoteName)
        .toList();
  }

  private void notifyGameStepChanged(final boolean loadedFromSavedGame) {
    final GameStep currentStep = getCurrentStep();
    final String stepName = currentStep.getName();
    final String delegateName = currentStep.getDelegate().getName();
    final String displayName = currentStep.getDisplayName();
    final int round = gameData.getSequence().getRound();
    final GamePlayer gamePlayer = currentStep.getPlayerId();
    gameData.fireGameDataEvent(GameDataEvent.GAME_STEP_CHANGED);
    // A joining observer's copy of the game must have all of a step change or none of it
    delegateExecutionManager.enterDelegateExecution();
    try {
      getGameModifiedBroadcaster()
          .stepChanged(stepName, delegateName, gamePlayer, round, displayName, loadedFromSavedGame);
    } finally {
      delegateExecutionManager.leaveDelegateExecution();
    }
  }

  private String isOrAre(String playerName) {
    if (playerName.endsWith("s") || playerName.endsWith("ese") || playerName.endsWith("ish")) {
      return "are";
    } else {
      return "is";
    }
  }

  private void addPlayerTypesToGameData(
      final Collection<Player> localPlayers,
      final PlayerManager allPlayers,
      final IDelegateBridge bridge) {
    final GameData data = bridge.getData();
    // potential bugs with adding changes to a game that has not yet started and has no history
    // nodes yet. So wait for the first delegate to start before making changes.
    if (getCurrentStep() == null || getCurrentStep().getPlayerId() == null || firstRun) {
      firstRun = false;
      return;
    }
    // we can't add a new event or add new changes if we are not in a step.
    final HistoryNode curNode = data.getHistory().getLastNode();
    if (!(curNode instanceof Step)
        && !(curNode instanceof Event)
        && !(curNode instanceof EventChild)) {
      return;
    }
    final CompositeChange change = new CompositeChange();
    final Set<String> allPlayersString = allPlayers.getPlayers();
    bridge.getHistoryWriter().startEvent("Game Loaded");
    final var historyWriter = bridge.getHistoryWriter();
    for (final Player player : localPlayers) {
      allPlayersString.remove(player.getName());
      historyWriter.addChildToEvent(
          String.format(
              "%s %s now being played by: %s",
              player.getName(), isOrAre(player.getName()), player.getPlayerLabel()));

      final GamePlayer p = data.getPlayerList().getPlayerId(player.getName());
      final boolean isAi = player.isAi();
      @NonNls final String newWhoAmI = (isAi ? "AI" : "Human") + ":" + player.getPlayerLabel();
      if (!p.getWhoAmI().equals(newWhoAmI)) {
        change.add(ChangeFactory.changePlayerWhoAmIChange(p, newWhoAmI));
      }
    }
    final Iterator<String> playerIter = allPlayersString.iterator();
    while (playerIter.hasNext()) {
      final String player = playerIter.next();
      playerIter.remove();
      historyWriter.addChildToEvent(
          String.format("%s %s now being played by: Human:Client", player, isOrAre(player)));
      final GamePlayer p = data.getPlayerList().getPlayerId(player);
      final String newWhoAmI = "Human:Client";
      if (!p.getWhoAmI().equals(newWhoAmI)) {
        change.add(ChangeFactory.changePlayerWhoAmIChange(p, newWhoAmI));
      }
    }
    if (!change.isEmpty()) {
      bridge.addChange(change);
    }
    needToInitialize = false;
    if (!allPlayersString.isEmpty()) {
      throw new IllegalStateException(
          "Not all Player Types (ai/human/client) could be added to game data.");
    }
  }

  private IGameModifiedChannel getGameModifiedBroadcaster() {
    return new GameModifiedMessages(messengers, gameData);
  }

  @Override
  public void addChange(final Change change) {
    // let our channel subscriber do the change, that way all changes will happen in the same thread
    getGameModifiedBroadcaster().gameDataChanged(change);
  }

  @Override
  public @Nullable IRandomSource getRandomSource() {
    return randomSource;
  }

  public void setRandomSource(final IRandomSource randomSource) {
    this.randomSource = randomSource;
    delegateRandomSource = null;
  }

  public void stopGameSequence(final String status, final String title) {
    delegateExecutionStopped =
        launchAction.promptGameStop(
            status, title, getResourceLoader().getAssetPaths().stream().findAny().orElse(null));
  }

  public boolean isGameSequenceRunning() {
    return !delegateExecutionStopped;
  }
}
