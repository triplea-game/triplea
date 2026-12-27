package games.strategy.engine.framework.relay;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class NextHostTest {
  @Test
  void lobbyWindowReadsWhatTheGameHasWritten() throws Exception {
    final Path file = NextHost.createFile();
    final NextHost nextHost = new NextHost("Jürgen \"Ü\"", "Big World: 1942");

    nextHost.writeTo(file);

    assertThat(NextHost.take(file)).contains(nextHost);
    assertThat(file).doesNotExist();
  }

  @Test
  void gameThatEndsForAnotherReasonWritesNothing() throws Exception {
    final Path file = NextHost.createFile();

    assertThat(NextHost.take(file)).isEmpty();
    assertThat(file).doesNotExist();
  }

  @Test
  void brokenFileIsIgnored() throws Exception {
    final Path file = NextHost.createFile();
    Files.writeString(file, "{\"playerName\":");

    assertThat(NextHost.take(file)).isEmpty();
  }
}
