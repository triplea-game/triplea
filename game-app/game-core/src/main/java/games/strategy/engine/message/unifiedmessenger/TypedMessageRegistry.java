package games.strategy.engine.message.unifiedmessenger;

import com.google.common.base.Preconditions;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.triplea.http.client.web.socket.MessageEnvelope;
import org.triplea.java.StringUtils;

/** Reads messages by their label, and knows the handler of each type of message. */
public final class TypedMessageRegistry {
  private record Registration(GameMessageType<?> type, TypedMessageHandler<?, ?> handler) {}

  private final Map<String, Registration> registrationsByLabel = new ConcurrentHashMap<>();
  private final Map<GameMessageType<?>, Consumer<? extends GameMessage>> arrivalActions =
      new ConcurrentHashMap<>();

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
   * Registers what to do as soon as a message of this type arrives, before any later message is
   * handled. Later messages can be for another endpoint, which doesn't wait for the handler of this
   * one. The action holds up all messages of the connection, so it must be short.
   */
  public <T extends GameMessage> void registerArrivalAction(
      final GameMessageType<T> type, final Consumer<T> action) {
    arrivalActions.put(type, action);
  }

  /**
   * Returns the type of a message that another node sent to this one.
   *
   * @throws IllegalArgumentException If its label has no handler here.
   */
  public GameMessageType<?> typeOf(final MessageEnvelope envelope) {
    final String label = envelope.getMessageTypeId();
    final Registration registration = label == null ? null : registrationsByLabel.get(label);
    if (registration == null) {
      throw refusal("Unknown message: " + label);
    }
    return registration.type;
  }

  /**
   * Reads what another node sent as a message to this one.
   *
   * @throws IllegalArgumentException If its label has no handler here, or its content is not that
   *     of such a message.
   */
  public GameMessage read(final MessageEnvelope envelope) {
    return read(envelope, typeOf(envelope));
  }

  /**
   * Reads a message of the only type that is expected, eg: a reply.
   *
   * @throws IllegalArgumentException If it is no such message.
   */
  public static GameMessage read(
      final MessageEnvelope envelope, final GameMessageType<?> expected) {
    final String label = expected.getMessageTypeId();
    if (!envelope.messageTypeIs(expected)) {
      throw refusal("Expected a message " + label + ", but got " + envelope.getMessageTypeId());
    }
    final GameMessage message;
    try {
      message = envelope.getPayload(expected.getPayloadType());
    } catch (final RuntimeException e) {
      throw refusal("Not the content of a message " + label + ": " + e.getMessage());
    }
    if (message == null) {
      throw refusal("Message without content: " + label);
    }
    return message;
  }

  /** The reason can quote the message, so it is cut to what fits in a log. */
  private static IllegalArgumentException refusal(final String reason) {
    return new IllegalArgumentException(StringUtils.truncate(reason, 500));
  }

  @SuppressWarnings("unchecked")
  public void runArrivalAction(final GameMessage message) {
    final Consumer<? extends GameMessage> action = arrivalActions.get(GameMessageType.of(message));
    if (action != null) {
      ((Consumer<GameMessage>) action).accept(message);
    }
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
