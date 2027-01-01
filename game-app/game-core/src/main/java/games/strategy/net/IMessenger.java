package games.strategy.net;

import games.strategy.engine.message.GameMessenger;
import games.strategy.engine.message.RemoteCallMessenger;
import games.strategy.engine.message.unifiedmessenger.TypedMessageRegistry;
import java.io.Serializable;

/**
 * A simple way to connect multiple socket end points. An IMessenger listens for incoming messages,
 * and sends them to all registered listeners. Messages are received and sent in order. Note that
 * message listeners are multi threaded, in that they process messages from multiple nodes at the
 * same time, but no more than 1 message from any particular node at a time.
 */
public interface IMessenger {
  /**
   * Send a message to the given node. Returns immediately. If the message cannot be delivered, this
   * method will not throw an exception, but will fail silently.
   */
  void send(Serializable msg, INode to);

  /**
   * Captures a message now, to be sent when the returned action runs. A messenger that serializes
   * its messages does so before this method returns, so later changes to the message's objects are
   * not sent.
   */
  default Runnable prepareSend(final Serializable msg, final INode to) {
    return () -> send(msg, to);
  }

  /** Listen for messages. */
  void addMessageListener(IMessageListener listener);

  /** Get the local node. */
  INode getLocalNode();

  /** test the connection. */
  boolean isConnected();

  /** Shut the connection down. */
  void shutDown();

  /**
   * Am I the server node? There should only be one server node, and it should exist before other
   * nodes.
   */
  boolean isServer();

  /** Returns the local node if we are a server node. */
  INode getServerNode();

  /** Add a listener for change in connection status. */
  void addConnectionChangeListener(IConnectionChangeListener listener);

  /** Remove a listener for change in connection status. */
  void removeConnectionChangeListener(IConnectionChangeListener listener);

  /** Whether the messages of a game are JSON. Over sockets they are remote calls. */
  default boolean sendsJson() {
    return false;
  }

  /** Returns what sends the messages of a game over this connection, and gets those that arrive. */
  default GameMessenger newGameMessenger(final TypedMessageRegistry messageRegistry) {
    return new RemoteCallMessenger(this, messageRegistry);
  }
}
