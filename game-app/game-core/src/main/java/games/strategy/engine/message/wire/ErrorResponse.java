package games.strategy.engine.message.wire;

import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.SenderRule;
import javax.annotation.Nullable;
import lombok.AllArgsConstructor;
import lombok.Getter;

/** Reply to a request that can be refused, with the reason, or null if it was carried out. */
@AllArgsConstructor
public class ErrorResponse implements GameMessage {
  public static final GameMessageType<ErrorResponse> TYPE =
      GameMessageType.of("reply.errorResponse", SenderRule.REPLY, ErrorResponse.class);

  @Getter @Nullable private final String error;
}
