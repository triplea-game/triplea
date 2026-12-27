package games.strategy.engine.message;

import games.strategy.engine.message.json.OpenTurn;
import games.strategy.engine.message.unifiedmessenger.TypedMessageRegistry;
import games.strategy.engine.message.unifiedmessenger.UnifiedMessenger;
import games.strategy.net.IMessenger;
import games.strategy.net.INode;
import java.util.Collection;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Sends each message as the remote call that it stands for, which the players of all releases
 * understand. The handler of the message makes that call on this node, with a proxy as the
 * endpoint, so a node registers the handlers of what it sends, too.
 */
public class RemoteCallMessenger implements GameMessenger {
  private final IMessenger messenger;
  private final TypedMessageRegistry messageRegistry;
  private final IRemoteMessenger remoteMessenger;
  private final IChannelMessenger channelMessenger;

  public RemoteCallMessenger(
      final IMessenger messenger, final TypedMessageRegistry messageRegistry) {
    this.messenger = messenger;
    this.messageRegistry = messageRegistry;
    final UnifiedMessenger unifiedMessenger = new UnifiedMessenger(messenger);
    remoteMessenger = new RemoteMessenger(unifiedMessenger);
    channelMessenger = new ChannelMessenger(unifiedMessenger);
  }

  @Override
  public void sendChannelMessage(final RemoteName channel, final GameMessage message) {
    makeCall(message, channelMessenger.getChannelBroadcaster(channel));
  }

  @Override
  @SuppressWarnings("unchecked")
  public <T extends IChannelSubscriber> void sendChannelMessage(
      final RemoteName channel, final Supplier<GameMessage> message, final Consumer<T> localCall) {
    localCall.accept((T) channelMessenger.getChannelBroadcaster(channel));
  }

  /** The hub knows which node has the remote. */
  @Override
  public void sendRemoteMessage(
      final INode client, final RemoteName remote, final GameMessage request) {
    makeCall(request, remoteMessenger.getRemote(remote, true));
  }

  /** The hub knows which node has the remote. */
  @Override
  public <R extends GameMessage> R invokeRemoteMessage(
      final INode receiver,
      final RemoteName remote,
      final GameMessage request,
      final GameMessageType<R> replyType) {
    return replyType.getPayloadType().cast(makeCall(request, remoteMessenger.getRemote(remote)));
  }

  private GameMessage makeCall(final GameMessage message, final Object proxy) {
    final INode outerSender = MessageContext.getSender();
    MessageContext.setSenderNodeForThread(messenger.getLocalNode());
    try {
      return messageRegistry.handle(message, proxy);
    } finally {
      MessageContext.setSenderNodeForThread(outerSender);
    }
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

  /** Remote calls don't depend on the turn. */
  @Override
  public OpenTurn openTurn(final INode player, final Collection<RemoteName> delegates) {
    return OpenTurn.NONE;
  }

  @Override
  public String toString() {
    return remoteMessenger.toString();
  }
}
