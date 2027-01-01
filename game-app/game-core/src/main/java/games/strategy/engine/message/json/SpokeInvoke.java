package games.strategy.engine.message.json;

import static com.google.common.base.Preconditions.checkNotNull;

import games.strategy.engine.message.wire.NodeData;
import java.io.Serializable;
import java.util.UUID;
import javax.annotation.Nullable;
import org.triplea.http.client.web.socket.MessageEnvelope;

/**
 * A message that the hub node passes on to a node that implements the end point. Only the hub node
 * creates instances of this class, each from a {@link HubInvoke}.
 *
 * @param methodCallId Null if the invoker doesn't wait for a reply.
 * @param invoker The node that sent the {@link HubInvoke}.
 */
public record SpokeInvoke(
    @Nullable UUID methodCallId, String endPointName, MessageEnvelope message, NodeData invoker)
    implements Serializable {

  public SpokeInvoke {
    checkNotNull(endPointName);
    checkNotNull(message);
    checkNotNull(invoker);
  }

  public boolean needsReply() {
    return methodCallId != null;
  }
}
