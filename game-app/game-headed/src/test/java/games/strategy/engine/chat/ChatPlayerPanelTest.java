package games.strategy.engine.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.net.Messengers;
import java.util.List;
import javax.swing.Action;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.triplea.domain.data.UserName;
import org.triplea.http.client.lobby.web.socket.messages.envelopes.chat.ChatParticipant;

class ChatPlayerPanelTest {
  private static final ChatParticipant MODERATOR =
      ChatParticipant.builder().userName("mod").playerChatId("1").isModerator(true).build();
  private static final ChatParticipant PLAYER =
      ChatParticipant.builder().userName("player").playerChatId("2").build();

  /** Returns what a moderator can choose from on right-clicking a player. */
  private static List<String> menuOfModerator(final ChatTransmitter chatTransmitter)
      throws Exception {
    when(chatTransmitter.getLocalUserName()).thenReturn(UserName.of("mod"));
    when(chatTransmitter.connect()).thenReturn(List.of(MODERATOR, PLAYER));
    final ChatPlayerPanel panel = new ChatPlayerPanel(new Chat(chatTransmitter));
    // the panel fills its list of players on the EDT
    SwingUtilities.invokeAndWait(() -> {});
    return panel.actionFactories.get(0).mouseOnPlayer(PLAYER).stream()
        .map(action -> (String) action.getValue(Action.NAME))
        .toList();
  }

  @Test
  void moderatorOfAGameCanMuteDisconnectAndBan() throws Exception {
    final MessengersChatTransmitter gameChat = mock(MessengersChatTransmitter.class);
    when(gameChat.getMessengers()).thenReturn(mock(Messengers.class));

    assertThat(menuOfModerator(gameChat))
        .containsExactly(
            "Slap player",
            "Ignore",
            "Report player...",
            "Mute / Unmute player",
            "Disconnect player",
            "Ban player");
  }

  @Test
  void actionsThatNeedAGameAreLeftOutInTheLobby() throws Exception {
    assertThat(menuOfModerator(mock(ChatTransmitter.class)))
        .containsExactly("Slap player", "Ignore", "Report player...");
  }
}
