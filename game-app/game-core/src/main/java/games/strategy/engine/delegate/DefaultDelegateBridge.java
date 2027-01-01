package games.strategy.engine.delegate;

import games.strategy.engine.data.Change;
import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.display.DisplayMessages;
import games.strategy.engine.display.IDisplay;
import games.strategy.engine.framework.ServerGame;
import games.strategy.engine.history.IDelegateHistoryWriter;
import games.strategy.engine.player.Player;
import games.strategy.engine.player.PlayerMessages;
import games.strategy.engine.random.IRandomSource;
import games.strategy.engine.random.IRandomStats.DiceType;
import games.strategy.engine.random.RandomStats;
import games.strategy.triplea.ResourceLoader;
import games.strategy.triplea.ai.weak.WeakAi;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.triplea.sound.ISound;
import org.triplea.sound.SoundMessages;

/** Default implementation of DelegateBridge. */
@RequiredArgsConstructor
public class DefaultDelegateBridge implements IDelegateBridge {
  private final GameData gameData;
  private final ServerGame game;
  private final IDelegateHistoryWriter historyWriter;
  private final RandomStats randomStats;
  private final DelegateExecutionManager delegateExecutionManager;
  private final IRandomSource randomSource;

  @Override
  public GameData getData() {
    return gameData;
  }

  @Override
  public GamePlayer getGamePlayer() {
    return gameData.getSequence().getStep().getPlayerId();
  }

  /**
   * All delegates should use random data that comes from both players so that neither player
   * cheats.
   */
  @Override
  public int getRandom(
      final int max, final GamePlayer player, final DiceType diceType, final String annotation) {
    final int random = randomSource.getRandom(max, annotation);
    randomStats.addRandom(random, player, diceType);
    return random;
  }

  @Override
  public int[] getRandom(
      final int max,
      final int count,
      final GamePlayer player,
      final DiceType diceType,
      final String annotation) {
    final int[] randomValues = randomSource.getRandom(max, count, annotation);
    randomStats.addRandom(randomValues, player, diceType);
    return randomValues;
  }

  @Override
  public void addChange(final Change change) {
    if (change instanceof CompositeChange) {
      final CompositeChange c = (CompositeChange) change;
      if (c.getChanges().size() == 1) {
        addChange(c.getChanges().get(0));
        return;
      }
    }
    if (!change.isEmpty()) {
      game.addChange(change);
    }
  }

  @Override
  public IDelegateHistoryWriter getHistoryWriter() {
    return historyWriter;
  }

  private Object getOutbound(final Object o) {
    final Class<?>[] interfaces = o.getClass().getInterfaces();
    return delegateExecutionManager.newOutboundImplementation(o, interfaces);
  }

  @Override
  public Player getRemotePlayer() {
    return getRemotePlayer(getGamePlayer());
  }

  @Override
  public Player getRemotePlayer(final GamePlayer gamePlayer) {
    // Nobody plays the null player, eg: neutral countries
    return gamePlayer.isNull()
        ? new WeakAi(gamePlayer.getName())
        : (Player)
            getOutbound(
                new PlayerMessages(
                    game.getMessengers(),
                    game.getPlayerManager().getNode(gamePlayer.getName()),
                    gamePlayer));
  }

  @Override
  public IDisplay getDisplayChannelBroadcaster() {
    return (IDisplay) getOutbound(new DisplayMessages(game.getMessengers()));
  }

  @Override
  public ISound getSoundChannelBroadcaster() {
    return (ISound) getOutbound(new SoundMessages(game.getMessengers()));
  }

  @Override
  public void leaveDelegateExecution() {
    delegateExecutionManager.leaveDelegateExecution();
  }

  @Override
  public void enterDelegateExecution() {
    delegateExecutionManager.enterDelegateExecution();
  }

  @Override
  public void stopGameSequence(String status, String title) {
    game.stopGameSequence(status, title);
  }

  @Override
  public Optional<ResourceLoader> getResourceLoader() {
    return Optional.of(game.getResourceLoader());
  }
}
