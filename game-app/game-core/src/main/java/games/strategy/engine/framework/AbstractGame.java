package games.strategy.engine.framework;

import com.google.common.base.Preconditions;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameSequence;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.PlayerList;
import games.strategy.engine.data.PlayerManager;
import games.strategy.engine.data.properties.GameProperties;
import games.strategy.engine.display.IDisplay;
import games.strategy.engine.history.HistoryWriter;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.player.Player;
import games.strategy.engine.player.PlayerBridge;
import games.strategy.engine.random.IRandomStats;
import games.strategy.engine.random.IRemoteRandom;
import games.strategy.engine.vault.Vault;
import games.strategy.net.INode;
import games.strategy.net.Messengers;
import games.strategy.triplea.ResourceLoader;
import games.strategy.triplea.delegate.remote.DelegateMessages;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.annotation.Nullable;
import org.jetbrains.annotations.NonNls;
import org.triplea.sound.ISound;

/**
 * This abstract class keeps common variables and methods from a game (ClientGame or ServerGame).
 */
public abstract class AbstractGame implements IGame {
  @NonNls
  private static final String DISPLAY_CHANNEL =
      "games.strategy.engine.framework.AbstractGame.DISPLAY_CHANNEL";

  @NonNls
  private static final String SOUND_CHANNEL =
      "games.strategy.engine.framework.AbstractGame.SOUND_CHANNEL";

  protected final GameData gameData;

  /**
   * Kept because the game data has another history for a moment whenever it is copied for the
   * battle calculator, and whatever is written to that one is lost.
   */
  protected final HistoryWriter historyWriter;

  protected final Messengers messengers;
  protected volatile boolean isGameOver = false;
  protected final Vault vault;
  protected boolean firstRun = true;

  IGameModifiedChannel gameModifiedChannel;

  final Map<GamePlayer, Player> gamePlayers = new HashMap<>();
  final PlayerManager playerManager;

  @Nullable private IDisplay display;
  @Nullable private ISound sound;

  @Nullable private ResourceLoader resourceLoader;

  AbstractGame(
      final GameData data,
      final Set<Player> gamePlayers,
      final Map<String, INode> remotePlayerMapping,
      final Messengers messengers) {
    gameData = data;
    historyWriter = data.getHistory().getHistoryWriter();
    GameData.setCurrent(data);
    this.messengers = messengers;
    vault = new Vault(messengers);
    final Map<String, INode> allPlayers = new HashMap<>(remotePlayerMapping);
    for (final Player player : gamePlayers) {
      // this is necessary for Server games, but not needed for client games.
      allPlayers.put(player.getName(), messengers.getLocalNode());
    }
    playerManager = new PlayerManager(allPlayers);
    registerMessageHandlers(messengers, data);
    setupLocalPlayers(gamePlayers);
  }

  /** Registers the messages between the nodes of a game that runs. */
  public static void registerMessageHandlers(final Messengers messengers, final GameData data) {
    IGameModifiedChannel.registerHandlers(messengers, data);
    IDisplay.registerHandlers(messengers, data);
    Player.registerHandlers(messengers, data);
    ISound.registerHandlers(messengers, data);
    Vault.registerHandlers(messengers);
    IRemoteRandom.registerHandlers(messengers);
    IRandomStats.registerHandlers(messengers, data);
    IGameStepAdvancer.registerHandlers(messengers, data);
    IServerRemote.registerHandlers(messengers);
    DelegateMessages.registerHandlers(messengers, data);
  }

  @Override
  public void setResourceLoader(final ResourceLoader resourceLoader) {
    this.resourceLoader =
        Preconditions.checkNotNull(resourceLoader, "ResourceLoader needs to be non-null");
  }

  @Override
  public ResourceLoader getResourceLoader() {
    return Preconditions.checkNotNull(
        resourceLoader, "ResourceLoader has been accessed before setting it");
  }

  /**
   * Makes a save of this game resume it instead of starting it. Clients do this too, because the
   * host does so after it has sent them the game.
   *
   * @return false if the game was already started, eg: it comes from a save.
   */
  boolean markGameAsStarted() {
    final GameProperties properties = gameData.getProperties();
    if (properties.get(ServerGame.GAME_HAS_BEEN_SAVED_PROPERTY, false)) {
      return false;
    }
    properties.set(ServerGame.GAME_HAS_BEEN_SAVED_PROPERTY, true);
    return true;
  }

  /**
   * Leaves the current step for the one after it. The host does this when a step has ended, and a
   * client when the host has started another step, so that both count steps and rounds alike.
   *
   * @return whether a new round has begun.
   */
  boolean goToNextStep() {
    final GameSequence sequence = gameData.getSequence();
    final GameStep finishedStep = sequence.getStep();
    if (!finishedStep.hasReachedMaxRunCount()) {
      finishedStep.incrementRunCount();
    }
    final boolean isNewRound = sequence.next();
    if (isNewRound) {
      historyWriter.startNextRound(sequence.getRound());
    }
    return isNewRound;
  }

  private void setupLocalPlayers(final Set<Player> localPlayers) {
    final PlayerList playerList = gameData.getPlayerList();
    for (final Player gp : localPlayers) {
      final GamePlayer player = playerList.getPlayerId(gp.getName());
      gamePlayers.put(player, gp);
      gp.initialize(new PlayerBridge(this), player);
      final RemoteName descriptor = ServerGame.getRemoteName(gp.getGamePlayer());
      messengers.registerRemote(gp, descriptor);
    }
  }

  @Override
  public GameData getData() {
    return gameData;
  }

  @Override
  public Vault getVault() {
    return vault;
  }

  @Override
  public boolean isGameOver() {
    return isGameOver;
  }

  @Override
  public Messengers getMessengers() {
    return messengers;
  }

  @Override
  public PlayerManager getPlayerManager() {
    return playerManager;
  }

  public static RemoteName getDisplayChannel() {
    return new RemoteName(DISPLAY_CHANNEL, IDisplay.class);
  }

  @Override
  public void setDisplay(final @Nullable IDisplay display) {
    if (Objects.equals(this.display, display)) {
      return;
    }

    if (this.display != null) {
      messengers.unregisterChannelSubscriber(this.display, getDisplayChannel());
      this.display.shutDown();
    }
    if (display != null) {
      messengers.registerChannelSubscriber(display, getDisplayChannel());
    }
    this.display = display;
  }

  public static RemoteName getSoundChannel() {
    return new RemoteName(SOUND_CHANNEL, ISound.class);
  }

  @Override
  public void setSoundChannel(final @Nullable ISound soundChannel) {
    if (Objects.equals(sound, soundChannel)) {
      return;
    }
    if (sound != null) {
      messengers.unregisterChannelSubscriber(sound, getSoundChannel());
    }
    if (soundChannel != null) {
      messengers.registerChannelSubscriber(soundChannel, getSoundChannel());
    }
    sound = soundChannel;
  }
}
