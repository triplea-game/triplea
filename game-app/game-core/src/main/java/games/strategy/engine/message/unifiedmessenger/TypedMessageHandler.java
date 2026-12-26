package games.strategy.engine.message.unifiedmessenger;

import games.strategy.engine.message.GameMessage;

/**
 * Carries out a message with the local endpoint that it is for, and returns the reply.
 *
 * @param <T> The type of the message.
 * @param <I> The type of the endpoint, eg: a delegate.
 */
@FunctionalInterface
public interface TypedMessageHandler<T extends GameMessage, I> {
  GameMessage handle(T message, I implementor);
}
