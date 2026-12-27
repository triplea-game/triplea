package games.strategy.engine.message.json;

import static com.google.common.base.Preconditions.checkNotNull;

import java.io.Serializable;
import java.util.UUID;
import javax.annotation.Nullable;
import org.triplea.http.client.web.socket.MessageEnvelope;

/**
 * A request to the hub node to pass a message on to those who implement an end point. All remote
 * invocations originate as an instance of this class.
 *
 * @param methodCallId Null if the sender doesn't wait for a reply.
 */
public record HubInvoke(@Nullable UUID methodCallId, String endPointName, MessageEnvelope message)
    implements Serializable {

  public HubInvoke {
    checkNotNull(endPointName);
    checkNotNull(message);
  }

  boolean needsReply() {
    return methodCallId != null;
  }

  /** In characters, of everything that the sender chose. */
  int length() {
    return endPointName.length() + message.getLength();
  }
}
