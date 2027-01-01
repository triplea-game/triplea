package games.strategy.engine.message;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import org.triplea.http.client.web.socket.messages.MessageType;

/** The type of a message between the nodes of a game, which also says who may send it. */
@Getter
@EqualsAndHashCode(callSuper = true)
public final class GameMessageType<T extends GameMessage> extends MessageType<T> {
  private static final Map<Class<?>, GameMessageType<?>> TYPES = new ConcurrentHashMap<>();

  private final SenderRule senderRule;

  private GameMessageType(
      final String label, final SenderRule senderRule, final Class<T> payloadType) {
    super(label, payloadType);
    this.senderRule = senderRule;
  }

  /**
   * Creates the type of a message class, whose constant 'TYPE' it becomes.
   *
   * @param label Must be unique, and must not change once released. It isn't the name of the class,
   *     so that the class can be renamed or moved.
   */
  public static <X extends GameMessage> GameMessageType<X> of(
      final String label, final SenderRule senderRule, final Class<X> classType) {
    final GameMessageType<X> type = new GameMessageType<>(label, senderRule, classType);
    TYPES.put(classType, type);
    return type;
  }

  /** Returns the type of a message. */
  @SuppressWarnings("unchecked")
  public static <X extends GameMessage> GameMessageType<X> of(final X message) {
    return (GameMessageType<X>) TYPES.get(message.getClass());
  }
}
