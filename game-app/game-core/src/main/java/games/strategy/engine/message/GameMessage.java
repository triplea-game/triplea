package games.strategy.engine.message;

import org.triplea.http.client.web.socket.MessageEnvelope;
import org.triplea.http.client.web.socket.messages.WebSocketMessage;

/**
 * A message between the nodes of a game, which a relay carries as JSON. Its class has a constant
 * 'TYPE', and holds only texts, numbers, flags, and lists, maps or small classes of those.
 */
public interface GameMessage extends WebSocketMessage {
  @Override
  default MessageEnvelope toEnvelope() {
    return MessageEnvelope.packageMessage(GameMessageType.of(this), this);
  }
}
