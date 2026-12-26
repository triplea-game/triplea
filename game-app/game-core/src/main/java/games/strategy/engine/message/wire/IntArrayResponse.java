package games.strategy.engine.message.wire;

import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.SenderRule;
import lombok.AllArgsConstructor;
import lombok.Getter;

/** Reply with dice or other numbers. */
@AllArgsConstructor
public class IntArrayResponse implements GameMessage {
  public static final GameMessageType<IntArrayResponse> TYPE =
      GameMessageType.of("reply.intArrayResponse", SenderRule.REPLY, IntArrayResponse.class);

  @Getter private final int[] values;
}
