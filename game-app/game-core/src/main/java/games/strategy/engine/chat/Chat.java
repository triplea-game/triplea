package games.strategy.engine.chat;

import com.google.common.collect.EvictingQueue;
import com.google.common.collect.Sets;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.startup.mc.messages.ModeratorPromoted;
import games.strategy.net.Messengers;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import lombok.AccessLevel;
import lombok.Getter;
import org.triplea.domain.data.UserName;
import org.triplea.http.client.lobby.web.socket.messages.envelopes.chat.ChatParticipant;

/**
 * chat logic.
 *
 * <p>A chat can be bound to multiple chat panels.
 */
@SuppressWarnings("UnstableApiUsage")
public class Chat implements ChatClient {
  private final ChatTransmitter chatTransmitter;

  private final List<ChatMessageListener> chatMessageListeners = new CopyOnWriteArrayList<>();
  private final List<ChatPlayerListener> chatPlayerListeners = new CopyOnWriteArrayList<>();

  @Getter(AccessLevel.PACKAGE)
  private final SentMessagesHistory sentMessagesHistory;

  private final Collection<ChatParticipant> chatters = Sets.newConcurrentHashSet();

  /**
   * ChatHistory is used to copy chat contents from a game staging screen to an actual game once it
   * has started. For examples, players will chat during the staging screen, click play, then
   * in-game there is a new chat and we'll copy the history messages to that new chat.
   */
  @Getter
  private final Collection<ChatMessage> chatHistory =
      Collections.synchronizedCollection(EvictingQueue.create(50));

  private final Collection<UserName> ignoreList = new HashSet<>();
  @Getter private final UserName localUserName;
  private final Collection<BiConsumer<UserName, String>> statusUpdateListeners = new ArrayList<>();

  public Chat(final ChatTransmitter chatTransmitter) {
    this.localUserName = chatTransmitter.getLocalUserName();
    this.chatTransmitter = chatTransmitter;
    chatTransmitter.setChatClient(this);
    sentMessagesHistory = new SentMessagesHistory();
    chatters.addAll(chatTransmitter.connect());
    updateConnections();
  }

  /** The listener gets the name of each player whom the host makes a moderator. */
  public void addModeratorListener(final Consumer<String> listener) {
    if (chatTransmitter instanceof MessengersChatTransmitter messengersChatTransmitter) {
      final Messengers messengers = messengersChatTransmitter.getMessengers();
      messengers.addMessageListener(
          (msg, from) -> {
            if (msg instanceof ModeratorPromoted promoted
                && from.equals(messengers.getServerNode())) {
              listener.accept(promoted.getPlayerName());
            }
          });
    }
  }

  private void updateConnections() {
    final List<ChatParticipant> playerNames =
        chatters.stream()
            .sorted(Comparator.comparing(ChatParticipant::getUserName))
            .collect(Collectors.toList());

    chatPlayerListeners.forEach(listener -> listener.updatePlayerList(playerNames));
  }

  @Override
  public void connected(final List<ChatParticipant> chatters) {
    final String previousStatus = getStatus(localUserName);
    this.chatters.clear();
    this.chatters.addAll(chatters);
    updateConnections();
    // The lobby forgets a player's status when their last connection drops.
    if (!previousStatus.isEmpty() && getStatus(localUserName).isEmpty()) {
      updateStatus(previousStatus);
    }
  }

  @Override
  public void messageReceived(final UserName sender, final String message) {
    if (isIgnored(sender)) {
      return;
    }
    chatHistory.add(new ChatMessage(sender, message));
    chatMessageListeners.forEach(listener -> listener.messageReceived(sender, message));
  }

  @Override
  public void eventReceived(final String chatEvent) {
    chatMessageListeners.forEach(listener -> listener.eventReceived(chatEvent));
  }

  @Override
  public void participantAdded(final ChatParticipant chatParticipant) {
    chatters.add(chatParticipant);
    updateConnections();
    chatMessageListeners.forEach(
        listener ->
            listener.playerJoined(
                I18n.text("lobby.Chat.hasJoined", chatParticipant.getUserName())));
  }

  @Override
  public void participantRemoved(final UserName userName) {
    getAnyUserNameFromChatters(userName)
        .ifPresent(
            node -> {
              chatters.remove(node);
              updateConnections();
              chatMessageListeners.forEach(
                  listener ->
                      listener.playerLeft(I18n.text("lobby.Chat.hasLeft", node.getUserName())));
            });
  }

  private @Nonnull Optional<ChatParticipant> getAnyUserNameFromChatters(UserName userName) {
    return chatters.stream()
        .filter(chatter -> chatter.getUserName().equals(userName.getValue()))
        .findAny();
  }

  @Override
  public void slappedBy(final UserName from) {
    chatMessageListeners.forEach(listener -> listener.slapped(from));
  }

  @Override
  public void statusUpdated(final UserName userName, final String status) {
    getAnyUserNameFromChatters(userName)
        .ifPresent(
            node -> {
              node.setStatus(status);
              statusUpdateListeners.forEach(l -> l.accept(userName, status));
            });
  }

  void updateStatus(final String status) {
    chatTransmitter.updateStatus(status);
  }

  String getStatus(final UserName userName) {
    return getAnyUserNameFromChatters(userName).map(ChatParticipant::getStatus).orElse("");
  }

  void addChatListener(final ChatPlayerListener listener) {
    chatPlayerListeners.add(listener);
    updateConnections();
  }

  public void addChatListener(final ChatMessageListener listener) {
    chatMessageListeners.add(listener);
  }

  void addStatusUpdateListener(final BiConsumer<UserName, String> statusUpdateListener) {
    statusUpdateListeners.add(statusUpdateListener);
  }

  /** Stop receiving events from the messenger. */
  public void shutdown() {
    chatTransmitter.disconnect();
  }

  void sendSlap(final UserName userName) {
    chatTransmitter.slap(userName);
  }

  public void sendMessage(final String message) {
    chatTransmitter.sendMessage(message);
    sentMessagesHistory.append(message);
  }

  void setIgnored(final UserName userName, final boolean isIgnored) {
    if (isIgnored) {
      ignoreList.add(userName);
    } else {
      ignoreList.remove(userName);
    }
  }

  boolean isIgnored(final UserName userName) {
    return ignoreList.contains(userName);
  }

  Collection<UserName> getOnlinePlayers() {
    return chatters.stream()
        .map(ChatParticipant::getUserName)
        .map(UserName::of)
        .collect(Collectors.toSet());
  }

  /** Whether this is the chat of a network game, which has messengers, and not the lobby's. */
  public boolean isGameChat() {
    return chatTransmitter instanceof MessengersChatTransmitter;
  }

  public Messengers getMessengers() {
    if (!isGameChat()) {
      throw new UnsupportedOperationException(
          "getMessengers is to support legacy 'messengers' communication only");
    }
    return ((MessengersChatTransmitter) chatTransmitter).getMessengers();
  }
}
