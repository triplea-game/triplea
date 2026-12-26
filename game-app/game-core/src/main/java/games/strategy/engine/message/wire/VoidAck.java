package games.strategy.engine.message.wire;

import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.SenderRule;

/** Reply to every request that has nothing to answer, so that the caller still waits for it. */
public class VoidAck implements GameMessage {
  public static final GameMessageType<VoidAck> TYPE =
      GameMessageType.of("reply.voidAck", SenderRule.REPLY, VoidAck.class);
}
