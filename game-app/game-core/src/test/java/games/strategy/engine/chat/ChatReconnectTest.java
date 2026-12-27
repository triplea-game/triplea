package games.strategy.engine.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.triplea.domain.data.UserName;
import org.triplea.http.client.lobby.web.socket.messages.envelopes.chat.ChatParticipant;

class ChatReconnectTest {
  private final ChatTransmitter transmitter = mock(ChatTransmitter.class);
  private Chat chat;

  @BeforeEach
  void openChat() {
    when(transmitter.getLocalUserName()).thenReturn(UserName.of("me"));
    chat = new Chat(transmitter);
  }

  @Test
  void showsThePlayersAndStatusesOfTheNewListing() {
    chat.connected(List.of(chatter("me", ""), chatter("other", "AFK"), chatter("gone", "")));

    chat.connected(List.of(chatter("me", ""), chatter("other", "back")));

    assertThat(chat.getOnlinePlayers())
        .containsExactlyInAnyOrder(UserName.of("me"), UserName.of("other"));
    assertThat(chat.getStatus(UserName.of("other"))).isEqualTo("back");
  }

  @Test
  void sendsOwnStatusAgainWhenTheLobbyForgotIt() {
    chat.connected(List.of(chatter("me", "")));
    chat.statusUpdated(UserName.of("me"), "AFK");

    chat.connected(List.of(chatter("me", "")));

    verify(transmitter).updateStatus("AFK");
  }

  @Test
  void keepsTheStatusThatTheLobbyStillHas() {
    chat.connected(List.of(chatter("me", "AFK")));

    chat.connected(List.of(chatter("me", "set in another window")));

    assertThat(chat.getStatus(UserName.of("me"))).isEqualTo("set in another window");
    verify(transmitter, never()).updateStatus(any());
  }

  private static ChatParticipant chatter(final String name, final String status) {
    return ChatParticipant.builder()
        .userName(name)
        .playerChatId("id-" + name)
        .status(status)
        .build();
  }
}
