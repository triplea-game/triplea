package games.strategy.engine.message.json;

import games.strategy.net.INode;
import java.util.UUID;

/**
 * A request that hasn't been answered yet.
 *
 * @param waitingOn The only node whose reply counts.
 * @param caller The node that gets the reply.
 */
record InvocationInProgress(UUID methodCallId, INode waitingOn, INode caller) {}
