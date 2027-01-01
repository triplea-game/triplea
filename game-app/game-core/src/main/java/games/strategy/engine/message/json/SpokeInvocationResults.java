package games.strategy.engine.message.json;

import static com.google.common.base.Preconditions.checkNotNull;

import java.io.Serializable;
import java.util.UUID;
import javax.annotation.Nullable;
import org.triplea.http.client.web.socket.MessageEnvelope;

/**
 * The answer to a {@link HubInvoke}, from the hub node to the node that waits for it.
 *
 * @param reply Null after a failure, or if the handler has no reply.
 * @param error Null unless the invocation failed.
 */
public record SpokeInvocationResults(
    UUID methodCallId, @Nullable MessageEnvelope reply, @Nullable RemoteError error)
    implements Serializable {

  public SpokeInvocationResults {
    checkNotNull(methodCallId);
  }
}
