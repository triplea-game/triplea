package games.strategy.engine.chat;

import games.strategy.engine.framework.I18n;
import games.strategy.engine.message.MessageContext;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.wire.VoidAck;
import games.strategy.net.IConnectionChangeListener;
import games.strategy.net.INode;
import games.strategy.net.Messengers;
import java.util.Collection;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.triplea.domain.data.UserName;
import org.triplea.http.client.lobby.web.socket.messages.envelopes.chat.ChatParticipant;
import org.triplea.java.StringUtils;
import org.triplea.java.concurrency.AsyncRunner;

/** Chat transmitter that sends and receives messages over Java NIO sockets. */
@Slf4j
public class MessengersChatTransmitter implements ChatTransmitter {
  private final UserName userName;
  @Getter private final Messengers messengers;
  private IConnectionChangeListener interruptionListener;

  private IChatChannel chatChannelSubscriber;

  private final String chatName;
  private final String chatChannelName;

  public MessengersChatTransmitter(final String chatName, final Messengers messengers) {
    this.userName = messengers.getLocalNode().getPlayerUserName();
    this.messengers = messengers;
    this.chatName = chatName;
    this.chatChannelName = ChatController.getChatChannelName(chatName);
  }

  @Override
  public void setChatClient(final ChatClient chatClient) {
    chatChannelSubscriber = chatChannelSubscriber(chatClient);
    interruptionListener = interruptionListener(chatClient);
  }

  private IConnectionChangeListener interruptionListener(final ChatClient chatClient) {
    return new IConnectionChangeListener() {
      @Override
      public void connectionAdded(final INode to) {}

      @Override
      public void connectionRemoved(final INode to) {}

      @Override
      public void connectionInterrupted(final INode node) {
        chatClient.eventReceived(
            node.equals(messengers.getLocalNode())
                ? I18n.text("lobby.MessengersChatTransmitter.youAreInterrupted")
                : I18n.text(
                    "lobby.MessengersChatTransmitter.isInterrupted", node.getPlayerUserName()));
      }

      @Override
      public void connectionRestored(final INode node) {
        chatClient.eventReceived(
            node.equals(messengers.getLocalNode())
                ? I18n.text("lobby.MessengersChatTransmitter.youAreBack")
                : I18n.text("lobby.MessengersChatTransmitter.isBack", node.getPlayerUserName()));
      }
    };
  }

  private IChatChannel chatChannelSubscriber(final ChatClient chatClient) {
    return new IChatChannel() {
      @Override
      public void chatOccurred(final String message) {
        chatClient.messageReceived(MessageContext.getSender().getPlayerUserName(), message);
      }

      @Override
      public void slapOccurred(final UserName slappedPlayer) {
        final UserName slapper = MessageContext.getSender().getPlayerUserName();
        if (slappedPlayer.equals(userName)) {
          chatClient.slappedBy(slapper);
        } else {
          chatClient.eventReceived(
              I18n.text("lobby.MessengersChatTransmitter.wasSlapped", slappedPlayer, slapper));
        }
      }

      @Override
      public void speakerAdded(final ChatParticipant chatParticipant) {
        chatClient.participantAdded(chatParticipant);
      }

      @Override
      public void speakerRemoved(final UserName userName) {
        chatClient.participantRemoved(userName);
      }

      @Override
      public void ping() {}

      @Override
      public void statusChanged(final UserName userName, final String status) {
        chatClient.statusUpdated(userName, status);
      }
    };
  }

  @Override
  public Collection<ChatParticipant> connect() {
    IChatChannel.registerHandlers(messengers);
    IChatController.registerHandlers(messengers);
    messengers.addChatChannelSubscriber(chatChannelSubscriber, chatChannelName);
    messengers.addConnectionChangeListener(interruptionListener);
    return messengers
        .invokeRemoteMessage(
            ChatController.getChatControllerRemoteName(chatName),
            new IChatController.JoinChatRequest(),
            IChatController.JoinChatResponse.TYPE)
        .getChatParticipants();
  }

  @Override
  public void disconnect() {
    messengers.removeConnectionChangeListener(interruptionListener);
    if (messengers.isConnected()) {
      messengers.invokeRemoteMessage(
          ChatController.getChatControllerRemoteName(chatName),
          new IChatController.LeaveChatRequest(),
          VoidAck.TYPE);
    }
    messengers.unregisterChannelSubscriber(
        chatChannelSubscriber, new RemoteName(chatChannelName, IChatChannel.class));
  }

  @Override
  public void slap(final UserName userName) {
    messengers.sendChannelMessage(
        new RemoteName(chatChannelName, IChatChannel.class),
        new IChatChannel.SlapMessage(userName));
  }

  @Override
  public void updateStatus(final String status) {
    final RemoteName chatControllerName = ChatController.getChatControllerRemoteName(chatName);
    AsyncRunner.runAsync(
            () ->
                messengers.invokeRemoteMessage(
                    chatControllerName,
                    new IChatController.SetChatStatusMessage(status),
                    VoidAck.TYPE))
        .exceptionally(throwable -> log.warn("Error updating status", throwable));
  }

  @Override
  public UserName getLocalUserName() {
    return messengers.getLocalNode().getPlayerUserName();
  }

  @Override
  public void sendMessage(final String message) {
    messengers.sendChannelMessage(
        new RemoteName(chatChannelName, IChatChannel.class),
        new IChatChannel.ChatMessage(
            StringUtils.truncate(message, IChatChannel.ChatMessage.MAX_LENGTH)));
  }
}
