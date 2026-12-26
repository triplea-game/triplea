package games.strategy.engine.message;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.mock;

import games.strategy.engine.message.unifiedmessenger.TypedMessageHandler;
import games.strategy.net.Messengers;
import java.util.HashMap;
import java.util.Map;
import lombok.Getter;
import org.triplea.http.client.web.socket.messages.MessageType;

/** Stands in for another node: it gets messages as JSON, and passes them to its own handlers. */
public final class JsonReceiver {
  /** The node registers its handlers here. */
  @Getter private final Messengers messengers = mock(Messengers.class);

  private final Map<Class<?>, TypedMessageHandler<GameMessage, Object>> handlers = new HashMap<>();

  public JsonReceiver() {
    doAnswer(
            invocation -> {
              final MessageType<?> type = invocation.getArgument(0);
              return handlers.put(type.getPayloadType(), invocation.getArgument(1));
            })
        .when(messengers)
        .registerMessageHandler(any(), any());
    doCallRealMethod().when(messengers).registerAction(any(), any());
  }

  /** Returns the reply as it reaches the sender. */
  public GameMessage handle(final GameMessage message, final Object implementor) {
    return sendAsJson(handlers.get(message.getClass()).handle(sendAsJson(message), implementor));
  }

  private static GameMessage sendAsJson(final GameMessage message) {
    return message.toEnvelope().getPayload(message.getClass());
  }
}
