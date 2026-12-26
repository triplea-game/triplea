package games.strategy.engine.chat;

import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.SenderRule;
import games.strategy.net.Messengers;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import javax.annotation.Nonnull;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.triplea.http.client.lobby.web.socket.messages.envelopes.chat.ChatParticipant;
import org.triplea.java.StringUtils;

/**
 * A central controller of who is in the chat.
 *
 * <p>When joining you get a list of all the players currently in the chat and their statuses.
 */
public interface IChatController extends IRemote {
  static void registerHandlers(final Messengers messengers) {
    messengers.registerMessageHandler(
        JoinChatRequest.TYPE,
        (final JoinChatRequest request, final IChatController controller) ->
            new JoinChatResponse(new ArrayList<>(controller.joinChat())));
    messengers.registerAction(
        LeaveChatRequest.TYPE,
        (final LeaveChatRequest request, final IChatController controller) ->
            controller.leaveChat());
    messengers.registerAction(SetChatStatusMessage.TYPE, SetChatStatusMessage::invokeCallback);
  }

  /** Join the chat, returns the chatters currently in the chat. */
  @RemoteActionCode(0)
  Collection<ChatParticipant> joinChat();

  /** Typed request asking to join the chat. */
  class JoinChatRequest implements GameMessage {
    public static final GameMessageType<JoinChatRequest> TYPE =
        GameMessageType.of(
            "chatController.joinChatRequest", SenderRule.ANYONE, JoinChatRequest.class);
  }

  /** Typed reply carrying the chatters currently in the chat. */
  @AllArgsConstructor
  class JoinChatResponse implements GameMessage {
    public static final GameMessageType<JoinChatResponse> TYPE =
        GameMessageType.of(
            "chatController.joinChatResponse", SenderRule.REPLY, JoinChatResponse.class);

    @Getter private final List<ChatParticipant> chatParticipants;
  }

  @RemoteActionCode(1)
  void leaveChat();

  /** Typed request asking to leave the chat. */
  class LeaveChatRequest implements GameMessage {
    public static final GameMessageType<LeaveChatRequest> TYPE =
        GameMessageType.of(
            "chatController.leaveChatRequest", SenderRule.ANYONE, LeaveChatRequest.class);
  }

  @RemoteActionCode(2)
  void setStatus(String newStatus);

  @AllArgsConstructor
  class SetChatStatusMessage implements GameMessage {
    public static final GameMessageType<SetChatStatusMessage> TYPE =
        GameMessageType.of(
            "chatController.setChatStatus", SenderRule.ANYONE, SetChatStatusMessage.class);

    private static final int MAX_LENGTH = 200;

    @Nonnull private final String status;

    public void invokeCallback(IChatController iChatController) {
      iChatController.setStatus(StringUtils.truncate(status, MAX_LENGTH));
    }
  }

  /** A tag associated with a chat participant indicating the participant's role. */
  enum Tag {
    MODERATOR,
    NONE
  }
}
