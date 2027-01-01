package games.strategy.engine.framework.startup.mc;

import com.google.gson.annotations.JsonAdapter;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.wire.Base64Bytes;
import games.strategy.engine.message.wire.NodeData;
import games.strategy.engine.message.wire.VoidAck;
import games.strategy.net.INode;
import games.strategy.net.Messengers;
import java.util.Map;
import lombok.AllArgsConstructor;
import org.triplea.java.StringUtils;

/**
 * A callback remote. Allows the server to add the player as an observer when the game is in
 * progress.
 */
public interface IObserverWaitingToJoin extends IRemote {
  static void registerHandlers(final Messengers messengers) {
    messengers.registerAction(JoinGameRequest.TYPE, JoinGameRequest::invokeCallback);
    messengers.registerAction(CannotJoinGameRequest.TYPE, CannotJoinGameRequest::invokeCallback);
  }

  /** Returns what sends each call to the observer as a message. */
  static IObserverWaitingToJoin sendingTo(
      final INode observer, final RemoteName remote, final Messengers messengers) {
    return new IObserverWaitingToJoin() {
      @Override
      public void joinGame(final byte[] gameData, final Map<String, INode> players) {
        messengers.invokeRemoteMessage(
            observer, remote, new JoinGameRequest(gameData, players), VoidAck.TYPE);
      }

      @Override
      public void cannotJoinGame(final String reason) {
        messengers.sendRemoteMessage(observer, remote, new CannotJoinGameRequest(reason));
      }
    };
  }

  /**
   * This method should not return until the client is ready to start the game. This includes the
   * display running, with all remote and channel listeners set up.
   */
  @RemoteActionCode(1)
  void joinGame(byte[] gameData, Map<String, INode> players);

  /**
   * You could not join the game, usually this is due to an error. This doesn't wait for the
   * observer, as the caller can hold up the game.
   */
  @RemoteActionCode(0)
  void cannotJoinGame(String reason);

  /** Typed request asking the observer to join the running game. Blocks until it is ready. */
  class JoinGameRequest implements GameMessage {
    public static final GameMessageType<JoinGameRequest> TYPE =
        GameMessageType.of("observer.joinGameRequest", SenderRule.ENGINE, JoinGameRequest.class);

    @JsonAdapter(Base64Bytes.class)
    private final byte[] gameData;

    private final Map<String, NodeData> players;

    public JoinGameRequest(final byte[] gameData, final Map<String, INode> players) {
      this.gameData = gameData;
      this.players = NodeData.ofAll(players);
    }

    public void invokeCallback(final IObserverWaitingToJoin observer) {
      observer.joinGame(gameData, NodeData.toNodes(players));
    }
  }

  /** Typed request telling the observer it could not join. */
  @AllArgsConstructor
  class CannotJoinGameRequest implements GameMessage {
    public static final GameMessageType<CannotJoinGameRequest> TYPE =
        GameMessageType.of(
            "observer.cannotJoinGameRequest", SenderRule.ENGINE, CannotJoinGameRequest.class);

    private static final int MAX_LENGTH = 1000;

    private final String reason;

    public void invokeCallback(final IObserverWaitingToJoin observer) {
      observer.cannotJoinGame(StringUtils.truncate(reason, MAX_LENGTH));
    }
  }
}
