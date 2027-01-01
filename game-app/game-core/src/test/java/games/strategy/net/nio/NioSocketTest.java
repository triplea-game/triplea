package games.strategy.net.nio;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import games.strategy.net.DefaultObjectStreamFactory;
import java.nio.channels.SocketChannel;
import org.junit.jupiter.api.Test;

class NioSocketTest {
  /** Otherwise a player whose connection fails early waits for the host forever. */
  @Test
  void conversationOfAnAlreadyClosedConnectionIsClosed() throws Exception {
    final NioSocket socket =
        new NioSocket(new DefaultObjectStreamFactory(), mock(NioSocketListener.class));
    final QuarantineConversation conversation = mock(QuarantineConversation.class);
    final SocketChannel channel = SocketChannel.open();
    channel.configureBlocking(false);
    channel.close();

    socket.add(channel, conversation);

    verify(conversation).close();
    socket.shutDown();
  }
}
