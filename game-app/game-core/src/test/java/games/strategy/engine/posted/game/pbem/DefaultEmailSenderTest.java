package games.strategy.engine.posted.game.pbem;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.assertj.core.api.Assertions.assertThat;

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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

@Timeout(30)
class DefaultEmailSenderTest extends AbstractClientSettingTestCase {

  @Test
  void emailWithoutSaveGameHasTheSummary() throws Exception {
    assertThat(sendToLocalServer(null)).contains("Germans took Paris").doesNotContain("game.tsvg");
  }

  @Test
  void emailWithSaveGameHasTheSummaryAndTheFile(@TempDir final Path folder) throws Exception {
    final Path saveGame = Files.writeString(folder.resolve("saved"), "content");

    assertThat(sendToLocalServer(saveGame)).contains("Germans took Paris", "game.tsvg");
  }

  /** Returns the message as the mail server received it. */
  private static String sendToLocalServer(final Path saveGame) throws Exception {
    try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      ClientSetting.emailServerHost.setValue(server.getInetAddress().getHostAddress());
      ClientSetting.emailServerPort.setValue(server.getLocalPort());
      ClientSetting.emailServerSecurity.setValue(false);
      final CompletableFuture<String> received =
          CompletableFuture.supplyAsync(() -> receiveMessage(server));

      new DefaultEmailSender("ann@example.com", "password", "our game", "bob@example.com")
          .sendEmail("round 1", "Germans took Paris", saveGame, "game.tsvg");

      return received.get(10, TimeUnit.SECONDS);
    }
  }

  private static String receiveMessage(final ServerSocket server) {
    try (Socket client = server.accept();
        var in = new BufferedReader(new InputStreamReader(client.getInputStream(), US_ASCII))) {
      reply(client, "220 ready");
      while (!in.readLine().equals("DATA")) {
        reply(client, "250 ok");
      }
      reply(client, "354 go on");
      final StringBuilder message = new StringBuilder();
      for (String line = in.readLine(); !line.equals("."); line = in.readLine()) {
        message.append(line).append('\n');
      }
      reply(client, "250 ok");
      in.readLine();
      reply(client, "221 bye");
      return message.toString();
    } catch (final IOException e) {
      throw new IllegalStateException(e);
    }
  }

  private static void reply(final Socket client, final String line) throws IOException {
    client.getOutputStream().write((line + "\r\n").getBytes(US_ASCII));
  }
}
