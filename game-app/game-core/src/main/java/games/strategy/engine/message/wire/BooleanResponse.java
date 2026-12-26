package games.strategy.engine.message.wire;

import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.SenderRule;
import lombok.AllArgsConstructor;
import lombok.Getter;

/** Reply to a question that is answered with yes or no. */
@AllArgsConstructor
public class BooleanResponse implements GameMessage {
  public static final GameMessageType<BooleanResponse> TYPE =
      GameMessageType.of("reply.booleanResponse", SenderRule.REPLY, BooleanResponse.class);

  @Getter private final boolean value;
}
