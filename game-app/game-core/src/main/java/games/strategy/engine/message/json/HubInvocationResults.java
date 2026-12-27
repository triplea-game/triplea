package games.strategy.engine.message.json;

import static com.google.common.base.Preconditions.checkNotNull;

import java.io.Serializable;
import java.util.UUID;
import javax.annotation.Nullable;
import org.triplea.http.client.web.socket.MessageEnvelope;

/**
 * The answer to a {@link SpokeInvoke}, on its way to the hub node.
 *
 * @param reply Null after a failure, or if the handler has no reply.
 * @param error Null unless the invocation failed.
 */
public record HubInvocationResults(
    UUID methodCallId, @Nullable MessageEnvelope reply, @Nullable RemoteError error)
    implements Serializable {

  public HubInvocationResults {
    checkNotNull(methodCallId);
  }

  public static HubInvocationResults of(
      final UUID methodCallId, final TypedInvocationResult result) {
    if (result.getException() != null) {
      return new HubInvocationResults(methodCallId, null, RemoteError.of(result.getException()));
    }
    return new HubInvocationResults(
        methodCallId,
        result.getReturnValue() == null ? null : result.getReturnValue().toEnvelope(),
        null);
  }
}
