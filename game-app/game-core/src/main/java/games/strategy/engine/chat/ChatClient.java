package games.strategy.engine.chat;

import java.util.List;
import org.triplea.domain.data.UserName;
import org.triplea.http.client.lobby.web.socket.messages.envelopes.chat.ChatParticipant;

/**
 * ChatClient can also be thought of as a 'ChatListener' (it is not named so to avoid confusion with
 * {@code IChatListener}). This API is called when the server 'pushes' messages to the local client.
 *
 * <p>In other words, instances of this interface can be registered with a chat connection and the
 * API methods defined here are then used as callbacks, they are called by the server to notify the
 * local client of chat events.
 */
public interface ChatClient {
  /**
   * An (async) connection to server is established, for the first time or again after it was lost.
   * Not invoked for synchronous connections.
   *
   * @param chatters Everybody who is in the chat now.
   */
  void connected(List<ChatParticipant> chatters);

  /** A chat message has been received. */
  void messageReceived(UserName sender, String message);

  void eventReceived(String chatEvent);

  /**
   * A new chatter has joined.
   *
   * @param chatParticipant The newly joined chatter.
   */
  void participantAdded(ChatParticipant chatParticipant);

  /** A chatter has left chat. */
  void participantRemoved(UserName userName);

  /**
   * This method being called indicates the current player has been slapped.
   *
   * @param slapper The player that issued the slap.
   */
  void slappedBy(UserName slapper);

  /** Indicates a players status has changed. */
  void statusUpdated(UserName player, String status);
}
