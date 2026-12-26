package games.strategy.engine.chat;

import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IChannelSubscriber;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.SenderRule;
import games.strategy.net.Messengers;
import javax.annotation.Nonnull;
import lombok.AllArgsConstructor;
import org.triplea.domain.data.UserName;
import org.triplea.http.client.lobby.web.socket.messages.envelopes.chat.ChatParticipant;
import org.triplea.java.StringUtils;

/** Chat messages occur on this channel. */
public interface IChatChannel extends IChannelSubscriber {
  static void registerHandlers(final Messengers messengers) {
    messengers.registerAction(ChatMessage.TYPE, ChatMessage::invokeCallback);
    messengers.registerAction(SlapMessage.TYPE, SlapMessage::invokeCallback);
    messengers.registerAction(SpeakAddedMessage.TYPE, SpeakAddedMessage::invokeCallback);
    messengers.registerAction(SpeakerRemovedMessage.TYPE, SpeakerRemovedMessage::invokeCallback);
    messengers.registerAction(PingMessage.TYPE, PingMessage::invokeCallback);
    messengers.registerAction(StatusChangedMessage.TYPE, StatusChangedMessage::invokeCallback);
  }

  // we get the sender from MessageContext
  @RemoteActionCode(0)
  void chatOccurred(String message);

  @AllArgsConstructor
  class ChatMessage implements GameMessage {
    public static final GameMessageType<ChatMessage> TYPE =
        GameMessageType.of("chat.chat", SenderRule.ANYONE, ChatMessage.class);

    /** The chat window shows no more. */
    public static final int MAX_LENGTH = 200;

    @Nonnull private final String message;

    public void invokeCallback(IChatChannel iChatChannel) {
      iChatChannel.chatOccurred(StringUtils.truncate(message, MAX_LENGTH));
    }
  }

  @RemoteActionCode(2)
  void slapOccurred(UserName userName);

  @AllArgsConstructor
  class SlapMessage implements GameMessage {
    public static final GameMessageType<SlapMessage> TYPE =
        GameMessageType.of("chat.slap", SenderRule.ANYONE, SlapMessage.class);

    @Nonnull private final UserName userName;

    public void invokeCallback(IChatChannel iChatChannel) {
      iChatChannel.slapOccurred(userName);
    }
  }

  @RemoteActionCode(3)
  void speakerAdded(ChatParticipant chatParticipant);

  @AllArgsConstructor
  class SpeakAddedMessage implements GameMessage {
    public static final GameMessageType<SpeakAddedMessage> TYPE =
        GameMessageType.of("chat.speakAdded", SenderRule.ENGINE, SpeakAddedMessage.class);

    @Nonnull private final ChatParticipant chatParticipant;

    public void invokeCallback(IChatChannel iChatChannel) {
      iChatChannel.speakerAdded(chatParticipant);
    }
  }

  @RemoteActionCode(4)
  void speakerRemoved(UserName userName);

  @AllArgsConstructor
  class SpeakerRemovedMessage implements GameMessage {
    public static final GameMessageType<SpeakerRemovedMessage> TYPE =
        GameMessageType.of("chat.speakerRemoved", SenderRule.ENGINE, SpeakerRemovedMessage.class);

    @Nonnull private final String userName;

    public void invokeCallback(IChatChannel iChatChannel) {
      iChatChannel.speakerRemoved(UserName.of(userName));
    }
  }

  // purely here to keep connections open and stop NATs and crap from thinking that our connection
  // is closed when it is not.
  @RemoteActionCode(1)
  void ping();

  @AllArgsConstructor
  class PingMessage implements GameMessage {
    public static final GameMessageType<PingMessage> TYPE =
        GameMessageType.of("chat.ping", SenderRule.ENGINE, PingMessage.class);

    public void invokeCallback(IChatChannel iChatChannel) {
      iChatChannel.ping();
    }
  }

  @RemoteActionCode(5)
  void statusChanged(UserName userName, String status);

  @AllArgsConstructor
  class StatusChangedMessage implements GameMessage {
    public static final GameMessageType<StatusChangedMessage> TYPE =
        GameMessageType.of("chat.statusChanged", SenderRule.ENGINE, StatusChangedMessage.class);

    private final UserName userName;
    private final String status;

    public void invokeCallback(IChatChannel iChatChannel) {
      iChatChannel.statusChanged(userName, status);
    }
  }
}
