package games.strategy.net;

import games.strategy.engine.chat.IChatChannel;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.GameMessenger;
import games.strategy.engine.message.IChannelSubscriber;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.json.OpenTurn;
import games.strategy.engine.message.unifiedmessenger.TypedMessageHandler;
import games.strategy.engine.message.unifiedmessenger.TypedMessageRegistry;
import games.strategy.engine.message.wire.VoidAck;
import java.io.Serializable;
import java.util.Collection;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import lombok.ToString;

/** Convenience grouping of a messenger and what sends the messages of a game over it. */
@ToString
public class Messengers implements IMessenger, GameMessenger {
  private final IMessenger messenger;
  private final TypedMessageRegistry messageRegistry = new TypedMessageRegistry();
  private final GameMessenger gameMessenger;

  public Messengers(final IMessenger messenger) {
    this.messenger = messenger;
    gameMessenger = messenger.newGameMessenger(messageRegistry);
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

  /**
   * Registers what to do as soon as a message of this type arrives, before any later message is
   * handled. See {@link TypedMessageRegistry#registerArrivalAction}. Over sockets it never runs, as
   * only calls arrive there, and reading one adds the units that it names.
   */
  public <T extends GameMessage> void registerArrivalAction(
      final GameMessageType<T> type, final Consumer<T> action) {
    messageRegistry.registerArrivalAction(type, action);
  }

  @Override
  public void sendChannelMessage(final RemoteName channel, final GameMessage message) {
    gameMessenger.sendChannelMessage(channel, message);
  }

  @Override
  public <T extends IChannelSubscriber> void sendChannelMessage(
      final RemoteName channel, final Supplier<GameMessage> message, final Consumer<T> localCall) {
    gameMessenger.sendChannelMessage(channel, message, localCall);
  }

  @Override
  public void sendRemoteMessage(
      final INode client, final RemoteName remote, final GameMessage request) {
    gameMessenger.sendRemoteMessage(client, remote, request);
  }

  /** Sends a request to the host, which can be this node, and waits for its reply. */
  public <R extends GameMessage> R invokeRemoteMessage(
      final RemoteName remote, final GameMessage request, final GameMessageType<R> replyType) {
    return invokeRemoteMessage(getServerNode(), remote, request, replyType);
  }

  @Override
  public <R extends GameMessage> R invokeRemoteMessage(
      final INode receiver,
      final RemoteName remote,
      final GameMessage request,
      final GameMessageType<R> replyType) {
    return gameMessenger.invokeRemoteMessage(receiver, remote, request, replyType);
  }

  @Override
  public OpenTurn openTurn(final INode player, final Collection<RemoteName> delegates) {
    return gameMessenger.openTurn(player, delegates);
  }

  // TODO: API could be improved, perhaps return an optional, and/or store exact instance types from
  // constructor.
  public IServerMessenger getServerMessenger() {
    return (IServerMessenger) messenger;
  }

  public void addChatChannelSubscriber(
      final IChatChannel chatChannelSubscriber, final String chatChannelName) {
    gameMessenger.registerChannelSubscriber(
        chatChannelSubscriber, new RemoteName(chatChannelName, IChatChannel.class));
  }

  @Override
  public void registerChannelSubscriber(final Object implementor, final RemoteName channelName) {
    gameMessenger.registerChannelSubscriber(implementor, channelName);
  }

  @Override
  public void unregisterChannelSubscriber(final Object implementor, final RemoteName channelName) {
    gameMessenger.unregisterChannelSubscriber(implementor, channelName);
  }

  @Override
  public void holdBroadcasts(final RemoteName channelName, final INode node) {
    gameMessenger.holdBroadcasts(channelName, node);
  }

  @Override
  public void discardHeldBroadcasts(final RemoteName channelName, final INode node) {
    gameMessenger.discardHeldBroadcasts(channelName, node);
  }

  @Override
  public void dropBroadcasts(final RemoteName channelName, final Predicate<INode> sender) {
    gameMessenger.dropBroadcasts(channelName, sender);
  }

  @Override
  public void registerRemote(final Object implementor, final RemoteName name) {
    gameMessenger.registerRemote(implementor, name);
  }

  @Override
  public void registerSingleThreadedRemote(final Object implementor, final RemoteName name) {
    gameMessenger.registerSingleThreadedRemote(implementor, name);
  }

  @Override
  public void unregisterRemote(final String name) {
    gameMessenger.unregisterRemote(name);
  }

  public void unregisterRemote(final RemoteName name) {
    unregisterRemote(name.getName());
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
  public boolean sendsJson() {
    return messenger.sendsJson();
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
