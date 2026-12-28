package games.strategy.engine.posted.game.pbem;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.triplea.java.ThreadRunner;

class DefaultEmailSenderTimeoutTest extends AbstractClientSettingTestCase {

  @Test
  void givesUpOnServerThatAcceptsTheConnectionAndSaysNothing() throws Exception {
    // The system accepts connections for the socket; nothing here ever answers them.
    try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      assertSendingFailsInTime(server, null);
    }
  }

  @Test
  void givesUpOnServerThatStopsReadingTheMessage(@TempDir final Path folder) throws Exception {
    final Path saveGame = folder.resolve("game.tsvg");
    // Too large for the buffers of the connection, so that sending it has to wait for the server.
    Files.write(saveGame, new byte[20_000_000]);

    try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      ThreadRunner.runInNewThread(() -> answerUntilTheMessageStarts(server));
      assertSendingFailsInTime(server, saveGame);
    }
  }

  @Test
  void succeedsOnServerThatTakesTheMessageAndDoesNotAnswerQuit(@TempDir final Path folder)
      throws Exception {
    final Path saveGame = Files.write(folder.resolve("game.tsvg"), new byte[] {1, 2, 3});

    try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      ThreadRunner.runInNewThread(() -> answerAllButQuit(server));
      useServer(server);

      new DefaultEmailSender("ann@example.com", "password", "our game", "bob@example.com", 3000)
          .sendEmail("round 1", "text", saveGame, "game.tsvg");
    }
  }

  private static void assertSendingFailsInTime(final ServerSocket server, final Path saveGame) {
    useServer(server);
    final DefaultEmailSender sender =
        new DefaultEmailSender("ann@example.com", "password", "our game", "bob@example.com", 300);

    assertTimeoutPreemptively(
        Duration.ofSeconds(20),
        () ->
            assertThatThrownBy(() -> sender.sendEmail("round 1", "text", saveGame, "game.tsvg"))
                .isInstanceOf(IOException.class));
  }

  private static void useServer(final ServerSocket server) {
    ClientSetting.emailServerHost.setValue(server.getInetAddress().getHostAddress());
    ClientSetting.emailServerPort.setValue(server.getLocalPort());
    ClientSetting.emailServerSecurity.setValue(false);
  }

  /** The connection stays open, but nothing after the DATA command is read. */
  @SuppressWarnings("resource")
  private static void answerUntilTheMessageStarts(final ServerSocket server) {
    try {
      final Socket client = server.accept();
      final var in = new BufferedReader(new InputStreamReader(client.getInputStream(), US_ASCII));
      reply(client, "220 ready");
      while (!in.readLine().equals("DATA")) {
        reply(client, "250 ok");
      }
      reply(client, "354 go on");
    } catch (final IOException e) {
      throw new IllegalStateException(e);
    }
  }

  private static void answerAllButQuit(final ServerSocket server) {
    try (Socket client = server.accept()) {
      final var in = new BufferedReader(new InputStreamReader(client.getInputStream(), US_ASCII));
      reply(client, "220 ready");
      while (!in.readLine().equals("DATA")) {
        reply(client, "250 ok");
      }
      reply(client, "354 go on");
      while (!in.readLine().equals(".")) {
        // skip the message
      }
      reply(client, "250 ok");
      while (in.readLine() != null) {
        // say nothing until the sender hangs up
      }
    } catch (final IOException e) {
      throw new IllegalStateException(e);
    }
  }

  private static void reply(final Socket client, final String line) throws IOException {
    client.getOutputStream().write((line + "\r\n").getBytes(US_ASCII));
  }
}
