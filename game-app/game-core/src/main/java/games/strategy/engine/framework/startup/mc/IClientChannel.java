package games.strategy.engine.framework.startup.mc;

import com.google.gson.annotations.JsonAdapter;
import games.strategy.engine.framework.message.PlayerListing;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IChannelSubscriber;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.wire.Base64Bytes;
import games.strategy.engine.message.wire.NodeData;
import games.strategy.net.INode;
import games.strategy.net.Messengers;
import java.util.Map;
import lombok.AllArgsConstructor;

/**
 * A channel representing a remote client of a network game. Used by the server to notify clients of
 * various events.
 */
public interface IClientChannel extends IChannelSubscriber {
  RemoteName CHANNEL_NAME =
      new RemoteName(
          "games.strategy.engine.framework.ui.IClientChannel.CHANNEL", IClientChannel.class);

  static void registerHandlers(final Messengers messengers) {
    messengers.registerAction(
        PlayerListingChangedMessage.TYPE, PlayerListingChangedMessage::invokeCallback);
    messengers.registerAction(
        DoneSelectingPlayersMessage.TYPE, DoneSelectingPlayersMessage::invokeCallback);
    messengers.registerAction(GameResetMessage.TYPE, GameResetMessage::invokeCallback);
  }

  @RemoteActionCode(2)
  void playerListingChanged(PlayerListing listing);

  /** Typed broadcast that the player listing changed. */
  @AllArgsConstructor
  class PlayerListingChangedMessage implements GameMessage {
    public static final GameMessageType<PlayerListingChangedMessage> TYPE =
        GameMessageType.of(
            "client.playerListingChanged", SenderRule.ENGINE, PlayerListingChangedMessage.class);

    private final PlayerListing listing;

    public void invokeCallback(final IClientChannel clientChannel) {
      clientChannel.playerListingChanged(listing);
    }
  }

  /**
   * Invoked when all players have been selected. This event indicates the game is ready to start.
   *
   * @param players who is playing who.
   */
  @RemoteActionCode(0)
  void doneSelectingPlayers(byte[] gameData, Map<String, INode> players);

  /** Typed broadcast that all players have been selected and the game is ready to start. */
  class DoneSelectingPlayersMessage implements GameMessage {
    public static final GameMessageType<DoneSelectingPlayersMessage> TYPE =
        GameMessageType.of(
            "client.doneSelectingPlayers", SenderRule.ENGINE, DoneSelectingPlayersMessage.class);

    @JsonAdapter(Base64Bytes.class)
    private final byte[] gameData;

    private final Map<String, NodeData> players;

    public DoneSelectingPlayersMessage(final byte[] gameData, final Map<String, INode> players) {
      this.gameData = gameData;
      this.players = NodeData.ofAll(players);
    }

    public void invokeCallback(final IClientChannel clientChannel) {
      clientChannel.doneSelectingPlayers(gameData, NodeData.toNodes(players));
    }
  }

  @RemoteActionCode(1)
  void gameReset();

  /** Typed broadcast that the game was reset. */
  class GameResetMessage implements GameMessage {
    public static final GameMessageType<GameResetMessage> TYPE =
        GameMessageType.of("client.gameReset", SenderRule.ENGINE, GameResetMessage.class);

    public void invokeCallback(final IClientChannel clientChannel) {
      clientChannel.gameReset();
    }
  }
}
