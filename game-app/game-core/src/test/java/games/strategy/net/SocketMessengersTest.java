package games.strategy.net;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import games.strategy.engine.chat.Chat;
import games.strategy.engine.chat.ChatController;
import games.strategy.engine.chat.MessengersChatTransmitter;
import games.strategy.engine.framework.startup.mc.messages.ModeratorPromoted;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.triplea.domain.data.SystemId;

class SocketMessengersTest extends AbstractMessengersTest {
  private int port;

  @Override
  IServerMessenger newServerMessenger() throws Exception {
    final IServerMessenger server = new TestServerMessenger();
    server.setAcceptNewConnections(true);
    port = server.getLocalNode().getSocketAddress().getPort();
    return server;
  }

  @Override
  IClientMessenger newClientMessenger(final String name) throws Exception {
    return new ClientMessenger("localhost", port, name, SystemId.of(name));
  }

  @Test
  void onlyTheHostSaysWhoIsModerator() {
    new ChatController("chat", server, server.getServerMessenger());
    final List<String> shownToHost = moderatorsShownInChat(server);
    final List<String> shownToClient2 = moderatorsShownInChat(client2);

    client.send(new ModeratorPromoted("client"), server.getLocalNode());
    client.send(new ModeratorPromoted("client"), client2.getLocalNode());
    // Messages arrive in order, so the host has seen the frames when it answers this
    server.registerRemote((TestRemote) text -> text, REMOTE);
    ask(client, "next");
    server.send(new ModeratorPromoted("client2"), client2.getLocalNode());

    await().until(() -> !shownToClient2.isEmpty());
    assertThat(shownToClient2).containsExactly("client2");
    assertThat(shownToHost).isEmpty();
  }

  private static List<String> moderatorsShownInChat(final Messengers messengers) {
    final List<String> shown = new CopyOnWriteArrayList<>();
    new Chat(new MessengersChatTransmitter("chat", messengers)).addModeratorListener(shown::add);
    return shown;
  }
}
