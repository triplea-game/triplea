package games.strategy.engine.message.unifiedmessenger;

import com.google.common.base.Preconditions;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Knows the handler of each type of message. */
public final class TypedMessageRegistry {
  private record Registration(GameMessageType<?> type, TypedMessageHandler<?, ?> handler) {}

  private final Map<String, Registration> registrationsByLabel = new ConcurrentHashMap<>();

  /**
   * Registers the handler for a type of message, replacing the one it had. The registry outlives a
   * game while handlers can hold a game's data, so each new game registers its handlers again.
   *
   * @throws IllegalArgumentException If another type already has the label.
   */
  public <T extends GameMessage> void register(
      final GameMessageType<T> type, final TypedMessageHandler<T, ?> handler) {
    final Registration previous =
        registrationsByLabel.put(type.getMessageTypeId(), new Registration(type, handler));
    Preconditions.checkArgument(
        previous == null || previous.type.equals(type),
        "%s has the label of %s",
        type,
        previous == null ? null : previous.type);
  }

  /**
   * Carries out a message with the endpoint that it is for, and returns the reply.
   *
   * @throws IllegalArgumentException If the message has no handler.
   */
  @SuppressWarnings("unchecked")
  public GameMessage handle(final GameMessage message, final Object implementor) {
    final GameMessageType<?> type = GameMessageType.of(message);
    final Registration registration = registrationsByLabel.get(type.getMessageTypeId());
    Preconditions.checkArgument(registration != null, "No handler for %s", type);
    return ((TypedMessageHandler<GameMessage, Object>) registration.handler)
        .handle(message, implementor);
  }
}
