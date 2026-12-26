package games.strategy.engine.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.framework.startup.mc.messages.ModeratorPromoted;
import games.strategy.net.IMessageListener;
import games.strategy.net.INode;
import games.strategy.net.Messengers;
import games.strategy.net.Node;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ChatModeratorTest {
  private final INode host = new Node("host", InetAddress.getLoopbackAddress(), 1);
  private final INode player = new Node("player", InetAddress.getLoopbackAddress(), 2);
  private final List<String> shown = new ArrayList<>();
  private IMessageListener chatListener;

  @BeforeEach
  void openChat() {
    final Messengers messengers = mock(Messengers.class);
    when(messengers.getServerNode()).thenReturn(host);
    final MessengersChatTransmitter transmitter = mock(MessengersChatTransmitter.class);
    when(transmitter.getMessengers()).thenReturn(messengers);
    new Chat(transmitter).addModeratorListener(shown::add);
    final var listener = ArgumentCaptor.forClass(IMessageListener.class);
    verify(messengers).addMessageListener(listener.capture());
    chatListener = listener.getValue();
  }

  @Test
  void onlyTheHostSaysWhoIsModerator() {
    chatListener.messageReceived(new ModeratorPromoted("player"), player);
    chatListener.messageReceived(new ModeratorPromoted("another"), host);

    assertThat(shown).containsExactly("another");
  }

  @Test
  void longNameIsCut() {
    chatListener.messageReceived(new ModeratorPromoted("n".repeat(1000)), host);

    assertThat(shown).containsExactly("n".repeat(57) + "...");
  }
}
