package games.strategy.net;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.chat.IChatChannel;
import games.strategy.engine.message.ChannelMessenger;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IChannelMessenger;
import games.strategy.engine.message.IChannelSubscriber;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.IRemoteMessenger;
import games.strategy.engine.message.MessageContext;
import games.strategy.engine.message.RemoteMessenger;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.unifiedmessenger.TypedMessageHandler;
import games.strategy.engine.message.unifiedmessenger.TypedMessageRegistry;
import games.strategy.engine.message.unifiedmessenger.UnifiedMessenger;
import games.strategy.engine.message.wire.VoidAck;
import java.io.Serializable;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import lombok.ToString;

/** Convenience grouping of a messenger, remote messenger and channel messenger. */
@ToString
public class Messengers implements IMessenger, IRemoteMessenger, IChannelMessenger {
  private final IMessenger messenger;
  private final IRemoteMessenger remoteMessenger;
  private final IChannelMessenger channelMessenger;
  private final TypedMessageRegistry messageRegistry = new TypedMessageRegistry();

  public Messengers(final IMessenger messenger) {
    this.messenger = messenger;
    final UnifiedMessenger unifiedMessenger = new UnifiedMessenger(messenger);
    channelMessenger = new ChannelMessenger(unifiedMessenger);
    remoteMessenger = new RemoteMessenger(unifiedMessenger);
  }

  @VisibleForTesting
  public Messengers(
      final IMessenger messenger,
      final IRemoteMessenger remoteMessenger,
      final IChannelMessenger channelMessenger) {
    this.messenger = messenger;
    this.remoteMessenger = remoteMessenger;
    this.channelMessenger = channelMessenger;
  }

  /**
   * Registers how to carry out a type of message, before the endpoint that it is for. Every node
   * registers the messages that it sends as well as those that it gets.
   */
  public <T extends GameMessage, I> void registerMessageHandler(
      final GameMessageType<T> type, final TypedMessageHandler<T, I> handler) {
    messageRegistry.register(type, handler);
  }

  /** Registers how to carry out a type of message that has nothing to answer. */
  public <T extends GameMessage, I> void registerAction(
      final GameMessageType<T> type, final BiConsumer<T, I> action) {
    registerMessageHandler(
        type,
        (final T message, final I implementor) -> {
          action.accept(message, implementor);
          return new VoidAck();
        });
  }

  // A message is sent as the remote call that it stands for, which the players of all releases
  // understand: its handler makes the call on this node, with a proxy as the endpoint.

  /** Broadcasts a message to every subscriber of the channel. */
  public void sendChannelMessage(final RemoteName channel, final GameMessage message) {
    makeCall(message, getChannelBroadcaster(channel));
  }

  /**
   * Broadcasts a message about something that this node already has as objects, eg: a change to the
   * game. The subscribers on this node get those objects rather than the message.
   *
   * @param localCall Runs with each subscriber on this node, in the order of all broadcasts.
   */
  @SuppressWarnings("unchecked")
  public <T extends IChannelSubscriber> void sendChannelMessage(
      final RemoteName channel, final Supplier<GameMessage> message, final Consumer<T> localCall) {
    localCall.accept((T) getChannelBroadcaster(channel));
  }

  /** Sends a request without waiting for it, ignoring its reply. */
  public void sendRemoteMessage(final RemoteName remote, final GameMessage request) {
    makeCall(request, getRemote(remote, true));
  }

  /** Sends a request, which can be to this node, and waits for its reply. */
  public <R extends GameMessage> R invokeRemoteMessage(
      final RemoteName remote, final GameMessage request, final GameMessageType<R> replyType) {
    return replyType.getPayloadType().cast(makeCall(request, getRemote(remote)));
  }

  private GameMessage makeCall(final GameMessage message, final Object proxy) {
    final INode outerSender = MessageContext.getSender();
    MessageContext.setSenderNodeForThread(getLocalNode());
    try {
      return messageRegistry.handle(message, proxy);
    } finally {
      MessageContext.setSenderNodeForThread(outerSender);
    }
  }

  // TODO: API could be improved, perhaps return an optional, and/or store exact instance types from
  // constructor.
  public IServerMessenger getServerMessenger() {
    return (IServerMessenger) messenger;
  }

  public void addChatChannelSubscriber(
      final IChatChannel chatChannelSubscriber, final String chatChannelName) {
    channelMessenger.registerChannelSubscriber(
        chatChannelSubscriber, new RemoteName(chatChannelName, IChatChannel.class));
  }

  @Override
  public IChannelSubscriber getChannelBroadcaster(final RemoteName channelName) {
    return channelMessenger.getChannelBroadcaster(channelName);
  }

  @Override
  public void registerChannelSubscriber(final Object implementor, final RemoteName channelName) {
    channelMessenger.registerChannelSubscriber(implementor, channelName);
  }

  @Override
  public void unregisterChannelSubscriber(final Object implementor, final RemoteName channelName) {
    channelMessenger.unregisterChannelSubscriber(implementor, channelName);
  }

  @Override
  public void holdBroadcasts(final RemoteName channelName, final INode node) {
    channelMessenger.holdBroadcasts(channelName, node);
  }

  @Override
  public void discardHeldBroadcasts(final RemoteName channelName, final INode node) {
    channelMessenger.discardHeldBroadcasts(channelName, node);
  }

  @Override
  public void dropBroadcasts(final RemoteName channelName, final Predicate<INode> sender) {
    channelMessenger.dropBroadcasts(channelName, sender);
  }

  @Override
  public IRemote getRemote(final RemoteName name) {
    return remoteMessenger.getRemote(name);
  }

  @Override
  public IRemote getRemote(final RemoteName name, final boolean ignoreResults) {
    return remoteMessenger.getRemote(name, ignoreResults);
  }

  @Override
  public void registerRemote(final Object implementor, final RemoteName name) {
    remoteMessenger.registerRemote(implementor, name);
  }

  @Override
  public void registerSingleThreadedRemote(final Object implementor, final RemoteName name) {
    remoteMessenger.registerSingleThreadedRemote(implementor, name);
  }

  @Override
  public void unregisterRemote(final String name) {
    remoteMessenger.unregisterRemote(name);
  }

  @Override
  public void unregisterRemote(final RemoteName name) {
    remoteMessenger.unregisterRemote(name);
  }

  @Override
  public boolean hasLocalImplementor(final RemoteName name) {
    return remoteMessenger.hasLocalImplementor(name);
  }

  @Override
  public void send(final Serializable msg, final INode to) {
    messenger.send(msg, to);
  }

  public void sendToServer(final Serializable msg) {
    messenger.send(msg, messenger.getServerNode());
  }

  @Override
  public void addMessageListener(final IMessageListener listener) {
    messenger.addMessageListener(listener);
  }

  @Override
  public INode getLocalNode() {
    return messenger.getLocalNode();
  }

  @Override
  public boolean isConnected() {
    return messenger.isConnected();
  }

  @Override
  public void shutDown() {
    messenger.shutDown();
  }

  @Override
  public boolean isServer() {
    return messenger.isServer();
  }

  @Override
  public INode getServerNode() {
    return messenger.getServerNode();
  }

  @Override
  public void addConnectionChangeListener(final IConnectionChangeListener listener) {
    messenger.addConnectionChangeListener(listener);
  }

  @Override
  public void removeConnectionChangeListener(final IConnectionChangeListener listener) {
    messenger.removeConnectionChangeListener(listener);
  }
}
