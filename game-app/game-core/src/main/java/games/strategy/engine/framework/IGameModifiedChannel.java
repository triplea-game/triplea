package games.strategy.engine.framework;

import games.strategy.engine.data.Change;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.changefactory.ChangeSavers;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.history.RenderingData;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IChannelSubscriber;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.wire.EntityRef;
import games.strategy.engine.message.wire.SavedJson;
import games.strategy.net.Messengers;
import javax.annotation.Nullable;
import lombok.AllArgsConstructor;

/** All changes to game data (Changes and History events) can be tracked through this channel. */
public interface IGameModifiedChannel extends IChannelSubscriber {
  static void registerHandlers(final Messengers messengers, final GameData gameData) {
    messengers.registerAction(
        GameDataChangedMessage.TYPE,
        (final GameDataChangedMessage message, final IGameModifiedChannel channel) ->
            message.invokeCallback(channel, gameData));
    messengers.registerAction(
        StartHistoryEventMessage.TYPE,
        (final StartHistoryEventMessage message, final IGameModifiedChannel channel) ->
            message.invokeCallback(channel, gameData));
    messengers.registerAction(
        AddChildToEventMessage.TYPE,
        (final AddChildToEventMessage message, final IGameModifiedChannel channel) ->
            message.invokeCallback(channel, gameData));
    messengers.registerAction(
        StepChangedMessage.TYPE,
        (final StepChangedMessage message, final IGameModifiedChannel channel) ->
            message.invokeCallback(channel, gameData));
    messengers.registerAction(ShutDownMessage.TYPE, ShutDownMessage::invokeCallback);
    // The next message can be for the display, which doesn't wait for this channel, and can name a
    // unit that is new in one of these
    messengers.registerArrivalAction(
        GameDataChangedMessage.TYPE,
        message -> ChangeSavers.addMissingUnits(message.change.get(), newRefResolver(gameData)));
    messengers.registerArrivalAction(
        StartHistoryEventMessage.TYPE, message -> addMissingUnits(message.renderingData, gameData));
    messengers.registerArrivalAction(
        AddChildToEventMessage.TYPE, message -> addMissingUnits(message.renderingData, gameData));
  }

  private static GameRefResolver newRefResolver(final GameData gameData) {
    return new GameRefResolver(gameData);
  }

  private static @Nullable SavedJson writeRenderingData(
      final @Nullable Object renderingData, final GameData gameData) {
    return renderingData == null
        ? null
        : new SavedJson(
            RenderingData.write(renderingData, newRefResolver(gameData)).getAsJsonObject());
  }

  private static @Nullable Object readRenderingData(
      final @Nullable SavedJson renderingData, final GameData gameData) {
    return renderingData == null
        ? null
        : RenderingData.read(renderingData.get(), newRefResolver(gameData));
  }

  private static void addMissingUnits(
      final @Nullable SavedJson renderingData, final GameData gameData) {
    if (renderingData != null) {
      RenderingData.addMissingUnits(renderingData.get(), newRefResolver(gameData));
    }
  }

  @RemoteActionCode(1)
  void gameDataChanged(Change change);

  @RemoteActionCode(4)
  void startHistoryEvent(String event, @Nullable Object renderingData);

  /** Only hosts of older releases call this. */
  @RemoteActionCode(3)
  void startHistoryEvent(String event);

  @RemoteActionCode(0)
  void addChildToEvent(String text, @Nullable Object renderingData);

  /**
   * Invoked when a game step has changed.
   *
   * @param loadedFromSavedGame - true if the game step has changed because we were loaded from a
   *     saved game whose history already has the step.
   */
  @RemoteActionCode(5)
  void stepChanged(
      String stepName,
      String delegateName,
      GamePlayer player,
      int round,
      String displayName,
      boolean loadedFromSavedGame);

  @RemoteActionCode(2)
  void shutDown();

  class StartHistoryEventMessage implements GameMessage {
    public static final GameMessageType<StartHistoryEventMessage> TYPE =
        GameMessageType.of(
            "gameChange.startHistoryEvent", SenderRule.ENGINE, StartHistoryEventMessage.class);

    private final String event;
    @Nullable private final SavedJson renderingData;

    public StartHistoryEventMessage(
        final String event, final @Nullable Object renderingData, final GameData gameData) {
      this.event = event;
      this.renderingData = writeRenderingData(renderingData, gameData);
    }

    private void invokeCallback(final IGameModifiedChannel channel, final GameData gameData) {
      channel.startHistoryEvent(event, readRenderingData(renderingData, gameData));
    }
  }

  @AllArgsConstructor
  class StepChangedMessage implements GameMessage {
    public static final GameMessageType<StepChangedMessage> TYPE =
        GameMessageType.of("gameChange.stepChanged", SenderRule.ENGINE, StepChangedMessage.class);

    private final String stepName;
    private final String delegateName;

    /** Null for a step that belongs to no player, eg: the end of a round. */
    @Nullable private final EntityRef player;

    private final int round;
    private final String displayName;
    private final boolean loadedFromSavedGame;

    public void invokeCallback(final IGameModifiedChannel channel, final GameData gameData) {
      channel.stepChanged(
          stepName,
          delegateName,
          player == null ? null : player.resolvePlayer(gameData),
          round,
          displayName,
          loadedFromSavedGame);
    }
  }

  /**
   * The change is read only when it is its turn, because what it refers to can depend on the
   * changes before it.
   */
  class GameDataChangedMessage implements GameMessage {
    public static final GameMessageType<GameDataChangedMessage> TYPE =
        GameMessageType.of(
            "gameChange.gameDataChanged", SenderRule.ENGINE, GameDataChangedMessage.class);

    private final SavedJson change;

    public GameDataChangedMessage(final Change change, final GameData gameData) {
      this.change = new SavedJson(ChangeSavers.write(change, newRefResolver(gameData)));
    }

    private void invokeCallback(final IGameModifiedChannel channel, final GameData gameData) {
      channel.gameDataChanged(ChangeSavers.read(change.get(), newRefResolver(gameData)));
    }
  }

  class AddChildToEventMessage implements GameMessage {
    public static final GameMessageType<AddChildToEventMessage> TYPE =
        GameMessageType.of(
            "gameChange.addChildToEvent", SenderRule.ENGINE, AddChildToEventMessage.class);

    private final String text;
    @Nullable private final SavedJson renderingData;

    public AddChildToEventMessage(
        final String text, final @Nullable Object renderingData, final GameData gameData) {
      this.text = text;
      this.renderingData = writeRenderingData(renderingData, gameData);
    }

    private void invokeCallback(final IGameModifiedChannel channel, final GameData gameData) {
      channel.addChildToEvent(text, readRenderingData(renderingData, gameData));
    }
  }

  class ShutDownMessage implements GameMessage {
    public static final GameMessageType<ShutDownMessage> TYPE =
        GameMessageType.of("gameChange.shutDown", SenderRule.ENGINE, ShutDownMessage.class);

    public void invokeCallback(final IGameModifiedChannel channel) {
      channel.shutDown();
    }
  }
}
