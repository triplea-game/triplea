package games.strategy.engine.chat;

import games.strategy.engine.framework.I18n;
import java.util.Collection;
import java.util.List;
import lombok.AllArgsConstructor;
import org.triplea.domain.data.UserName;
import org.triplea.http.client.lobby.web.socket.messages.envelopes.chat.ChatEventReceivedMessage;
import org.triplea.http.client.lobby.web.socket.messages.envelopes.chat.ChatParticipant;
import org.triplea.http.client.lobby.web.socket.messages.envelopes.chat.ChatReceivedMessage;
import org.triplea.http.client.lobby.web.socket.messages.envelopes.chat.ChatterListingMessage;
import org.triplea.http.client.lobby.web.socket.messages.envelopes.chat.PlayerJoinedMessage;
import org.triplea.http.client.lobby.web.socket.messages.envelopes.chat.PlayerLeftMessage;
import org.triplea.http.client.lobby.web.socket.messages.envelopes.chat.PlayerSlapReceivedMessage;
import org.triplea.http.client.lobby.web.socket.messages.envelopes.chat.PlayerStatusUpdateReceivedMessage;
import org.triplea.http.client.web.socket.client.connections.PlayerToLobbyConnection;

/**
 * Chat transmitter designed to work with lobby, sends and receives messages over Websocket. This
 * class provides a send API and does wiring to connect callbacks from a {@code LobbyChatClient} to
 * a {@code ChatClient}.
 */
@AllArgsConstructor
public class LobbyChatTransmitter implements ChatTransmitter {
  private final PlayerToLobbyConnection playerToLobbyConnection;
  private final UserName localUserName;

  @Override
  public void setChatClient(final ChatClient chatClient) {
    playerToLobbyConnection.addMessageListener(
        ChatterListingMessage.TYPE, message -> chatClient.connected(message.getChatters()));

    playerToLobbyConnection.addMessageListener(
        PlayerStatusUpdateReceivedMessage.TYPE,
        message ->
            chatClient.statusUpdated(UserName.of(message.getUserName()), message.getStatus()));

    playerToLobbyConnection.addMessageListener(
        PlayerLeftMessage.TYPE,
        message -> chatClient.participantRemoved(UserName.of(message.getUserName())));

    playerToLobbyConnection.addMessageListener(
        PlayerJoinedMessage.TYPE,
        message -> chatClient.participantAdded(message.getChatParticipant()));

    playerToLobbyConnection.addMessageListener(
        ChatReceivedMessage.TYPE,
        message ->
            chatClient.messageReceived(UserName.of(message.getSender()), message.getMessage()));

    playerToLobbyConnection.addMessageListener(
        ChatEventReceivedMessage.TYPE, message -> chatClient.eventReceived(message.getMessage()));

    playerToLobbyConnection.addMessageListener(
        PlayerSlapReceivedMessage.TYPE, message -> handleSlapMessage(chatClient, message));

    playerToLobbyConnection.addConnectionResetListener(
        playerToLobbyConnection::sendConnectToChatMessage);

    playerToLobbyConnection.sendConnectToChatMessage();
  }

  private void handleSlapMessage(
      final ChatClient chatClient, final PlayerSlapReceivedMessage message) {
    if (localUserName.getValue().equals(message.getSlappedPlayer())) {
      chatClient.slappedBy(UserName.of(message.getSlappingPlayer()));
    } else {
      chatClient.eventReceived(
          I18n.text(
              "lobby.LobbyChatTransmitter.slapped",
              message.getSlappingPlayer(),
              message.getSlappedPlayer()));
    }
  }

  @Override
  public Collection<ChatParticipant> connect() {
    return List.of();
  }

  @Override
  public void disconnect() {
    playerToLobbyConnection.close();
  }

  @Override
  public void sendMessage(final String message) {
    playerToLobbyConnection.sendChatMessage(message);
  }

  @Override
  public void slap(final UserName userName) {
    playerToLobbyConnection.slapPlayer(userName);
  }

  @Override
  public void updateStatus(final String status) {
    playerToLobbyConnection.updateStatus(status);
  }

  @Override
  public UserName getLocalUserName() {
    return localUserName;
  }
}
