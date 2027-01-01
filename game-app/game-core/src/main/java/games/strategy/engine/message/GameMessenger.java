package games.strategy.engine.message;

import games.strategy.engine.message.json.OpenTurn;
import games.strategy.net.IMessenger;
import games.strategy.net.INode;
import java.util.Collection;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Sends the messages of a game to the endpoints that they are for, and hands the ones that arrive
 * to the endpoints on this node. How that is done depends on the connection, see {@link
 * IMessenger#newGameMessenger}.
 */
public interface GameMessenger {
  /** Broadcasts a message to every subscriber of the channel. */
  void sendChannelMessage(RemoteName channel, GameMessage message);

  /**
   * Broadcasts a message about something that this node already has as objects, eg: a change to the
   * game. The subscribers on this node get those objects rather than the message.
   *
   * @param message Not asked for its value if nobody needs it.
   * @param localCall Runs with each subscriber on this node, in the order of all broadcasts.
   */
  <T extends IChannelSubscriber> void sendChannelMessage(
      RemoteName channel, Supplier<GameMessage> message, Consumer<T> localCall);

  /**
   * Sends a request to a client without waiting for it, ignoring its reply. Only the host can do
   * this.
   */
  void sendRemoteMessage(INode client, RemoteName remote, GameMessage request);

  /**
   * Sends a request to the given node, which can be this one, and waits for its reply. Only the
   * host can ask another node than the host.
   */
  <R extends GameMessage> R invokeRemoteMessage(
      INode receiver, RemoteName remote, GameMessage request, GameMessageType<R> replyType);

  /** Registers a subscriber, which gets the broadcasts of the channel one after another. */
  void registerChannelSubscriber(Object implementor, RemoteName channelName);

  void unregisterChannelSubscriber(Object implementor, RemoteName channelName);

  /**
   * Keeps every later broadcast on the channel for the node, and sends them all, in order, once the
   * node subscribes. Only the server node can do this.
   */
  void holdBroadcasts(RemoteName channelName, INode node);

  /** Discards the broadcasts held for the node, if it has not subscribed by now. */
  void discardHeldBroadcasts(RemoteName channelName, INode node);

  /**
   * Drops every broadcast on the channel that comes from a matching node. Only the server node can
   * do this.
   */
  void dropBroadcasts(RemoteName channelName, Predicate<INode> sender);

  /** Registers the only implementor of a remote. Its requests can run at the same time. */
  void registerRemote(Object implementor, RemoteName name);

  /**
   * Registers a remote implementor whose calls run one after another, eg: a delegate, which checks
   * a request and then carries it out. A call can wait for the answer of a player, and the next one
   * waits as long, so the implementor must not be called to find that answer.
   */
  void registerSingleThreadedRemote(Object implementor, RemoteName name);

  void unregisterRemote(String name);

  /**
   * Lets a player on another node call the delegates of a step, until the returned turn is closed.
   * There is one open turn at a time.
   */
  OpenTurn openTurn(INode player, Collection<RemoteName> delegates);
}
