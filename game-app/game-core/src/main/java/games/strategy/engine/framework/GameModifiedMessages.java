package games.strategy.engine.framework;

import games.strategy.engine.data.Change;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.wire.EntityRef;
import games.strategy.net.Messengers;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import lombok.AllArgsConstructor;

/**
 * Sends the changes and the history of a game to every node as messages. This node gets the change
 * itself, as its own parts of the game can be in it.
 */
@AllArgsConstructor
public class GameModifiedMessages implements IGameModifiedChannel {
  private final Messengers messengers;
  private final GameData gameData;

  private void send(
      final Supplier<GameMessage> message, final Consumer<IGameModifiedChannel> localCall) {
    messengers.sendChannelMessage(IGame.GAME_MODIFICATION_CHANNEL, message, localCall);
  }

  @Override
  public void gameDataChanged(final Change change) {
    send(
        () -> new GameDataChangedMessage(change, gameData),
        channel -> channel.gameDataChanged(change));
  }

  @Override
  public void startHistoryEvent(final String event) {
    startHistoryEvent(event, null);
  }

  @Override
  public void startHistoryEvent(final String event, final @Nullable Object renderingData) {
    send(
        () -> new StartHistoryEventMessage(event, renderingData, gameData),
        channel -> channel.startHistoryEvent(event, renderingData));
  }

  @Override
  public void addChildToEvent(final String text, final @Nullable Object renderingData) {
    send(
        () -> new AddChildToEventMessage(text, renderingData, gameData),
        channel -> channel.addChildToEvent(text, renderingData));
  }

  @Override
  public void stepChanged(
      final String stepName,
      final String delegateName,
      final @Nullable GamePlayer player,
      final int round,
      final String displayName,
      final boolean loadedFromSavedGame) {
    messengers.sendChannelMessage(
        IGame.GAME_MODIFICATION_CHANNEL,
        new StepChangedMessage(
            stepName,
            delegateName,
            player == null ? null : EntityRef.of(player),
            round,
            displayName,
            loadedFromSavedGame));
  }

  @Override
  public void shutDown() {
    messengers.sendChannelMessage(IGame.GAME_MODIFICATION_CHANNEL, new ShutDownMessage());
  }
}
