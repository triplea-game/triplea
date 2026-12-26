package games.strategy.engine.message;

import games.strategy.net.INode;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Refuses a request of a node while an earlier one of it is still being answered. For requests that
 * stop the game for everyone, or whose answer is large.
 */
public class OneRequestAtATime {
  private final Set<INode> waitingNodes = ConcurrentHashMap.newKeySet();

  /**
   * Returns the answer.
   *
   * @throws IllegalStateException if the node waits for another answer already.
   */
  public <T> T answer(final INode sender, final Supplier<T> answer) {
    if (!waitingNodes.add(sender)) {
      throw new IllegalStateException(
          "Still answering the previous request of " + sender.getName());
    }
    try {
      return answer.get();
    } finally {
      waitingNodes.remove(sender);
    }
  }
}
