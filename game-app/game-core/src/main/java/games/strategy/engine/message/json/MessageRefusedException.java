package games.strategy.engine.message.json;

import games.strategy.engine.message.RemoteFailureException;
import games.strategy.engine.message.SenderRule;

/** The message isn't handled, because its sender may not send it, see {@link SenderRule}. */
public class MessageRefusedException extends RemoteFailureException {
  private static final long serialVersionUID = 4270912318064225631L;

  public MessageRefusedException(final String message) {
    super(message);
  }
}
