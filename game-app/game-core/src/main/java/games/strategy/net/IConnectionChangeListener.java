package games.strategy.net;

/**
 * A listener that receives notifications when the connection list maintained by a {@link
 * IServerMessenger} changes.
 */
public interface IConnectionChangeListener {
  /** A connection has been added. */
  void connectionAdded(INode to);

  /** A connection has been removed. */
  void connectionRemoved(INode to);

  /**
   * A connection has been broken for some seconds. It is restored, or else removed, within about a
   * minute. Only relay games tell, and tell every node; the node can be the local one.
   */
  default void connectionInterrupted(final INode node) {}

  default void connectionRestored(final INode node) {}
}
