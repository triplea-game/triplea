package games.strategy.engine.framework;

import games.strategy.engine.data.Change;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.history.EventChild;
import games.strategy.engine.history.HistoryWriter;
import javax.swing.SwingUtilities;

/**
 * Synchronizes a GameData by listening on the history channel for messages. All modifications to
 * the History are done in the SwingEventThread, so this class can be used to display a history tree
 * to the user.
 */
public class HistorySynchronizer {
  // Note the GameData here and the game are not the same we are keeping gameData in sync with the
  // history of the game by listening for changes. We do this because our data can change depending
  // where we are in history. We want to be able to do this without changing the data for the game.
  private final GameData gameData;
  private int currentRound;
  private final IGame game;
  private final IGameModifiedChannel gameModifiedChannelListener =
      new IGameModifiedChannel() {
        // The arguments can hold live collections of the running game, which the game thread may
        // modify once these methods return. So they are written out before returning, and only
        // reading them into our data is left to the Swing thread.

        @Override
        public void gameDataChanged(final Change change) {
          final byte[] changeBytes = GameDataUtils.gameObjectToBytes(change);
          SwingUtilities.invokeLater(
              () -> {
                final Change localizedChange = readIntoMyData(changeBytes);
                gameData.getHistory().getHistoryWriter().addChange(localizedChange);
              });
        }

        @Override
        public void startHistoryEvent(final String event, final Object renderingData) {
          startHistoryEvent(event);
          if (renderingData != null) {
            final byte[] renderingDataBytes = GameDataUtils.gameObjectToBytes(renderingData);
            SwingUtilities.invokeLater(
                () -> {
                  final Object translatedRenderingData = readIntoMyData(renderingDataBytes);
                  gameData
                      .getHistory()
                      .getHistoryWriter()
                      .setRenderingData(translatedRenderingData);
                });
          }
        }

        @Override
        public void startHistoryEvent(final String event) {
          SwingUtilities.invokeLater(
              () -> gameData.getHistory().getHistoryWriter().startEvent(event));
        }

        @Override
        public void addChildToEvent(final String text, final Object renderingData) {
          final byte[] renderingDataBytes = GameDataUtils.gameObjectToBytes(renderingData);
          SwingUtilities.invokeLater(
              () -> {
                final Object translatedRenderingData = readIntoMyData(renderingDataBytes);
                gameData
                    .getHistory()
                    .getHistoryWriter()
                    .addChildToEvent(new EventChild(text, translatedRenderingData));
              });
        }

        @Override
        public void stepChanged(
            final String stepName,
            final String delegateName,
            final GamePlayer player,
            final int round,
            final String displayName,
            final boolean loadedFromSavedGame) {
          // we dont need to advance the game step in this case
          if (loadedFromSavedGame) {
            return;
          }
          SwingUtilities.invokeLater(
              () -> {
                final HistoryWriter historyWriter = gameData.getHistory().getHistoryWriter();
                if (currentRound != round) {
                  currentRound = round;
                  historyWriter.startNextRound(currentRound);
                }
                final GamePlayer localizedPlayer =
                    GameDataUtils.translateIntoOtherGameData(player, gameData);
                historyWriter.startNextStep(stepName, delegateName, localizedPlayer, displayName);
              });
        }

        @Override
        public void shutDown() {}
      };

  public HistorySynchronizer(final GameData data, final IGame game) {
    // this is not the way to use this.
    if (game.getData() == data) {
      throw new IllegalStateException(
          "You dont need a history synchronizer to synchronize game data that is "
              + "managed by an IGame");
    }
    gameData = data;
    gameData.forceChangesOnlyInSwingEventThread();
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      currentRound = data.getSequence().getRound();
    }
    this.game = game;
    this.game
        .getMessengers()
        .registerChannelSubscriber(gameModifiedChannelListener, IGame.GAME_MODIFICATION_CHANNEL);
  }

  public void deactivate() {
    game.getMessengers()
        .unregisterChannelSubscriber(gameModifiedChannelListener, IGame.GAME_MODIFICATION_CHANNEL);
  }

  /**
   * Deserializes the object, resolving object references into gameData. Note that the history we
   * are syncing may refer to a different game data than the GameData held by the IGame. A clone is
   * made so that we can walk up and down the history without changing the game.
   */
  private <T> T readIntoMyData(final byte[] bytes) {
    return GameDataUtils.gameObjectFromBytes(bytes, gameData);
  }
}
