package games.strategy.engine.framework.relay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyPair;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.triplea.http.client.lobby.game.relay.Ed25519;

class PlayerKeyFileTest {
  @TempDir private Path folder;

  private static String publicKey(final KeyPair keys) {
    return Ed25519.toText(keys.getPublic());
  }

  @Test
  @DisplayName("A player keeps the same key from one run to the next")
  void sameKeyNextTime() {
    final Path file = folder.resolve("triplea").resolve("key");

    final KeyPair first = new PlayerKeyFile(file).loadOrCreate();
    final KeyPair second = new PlayerKeyFile(file).loadOrCreate();

    assertThat(publicKey(second)).isEqualTo(publicKey(first));
    assertThat(second.getPrivate()).isEqualTo(first.getPrivate());
  }

  @Test
  @DisplayName("Nobody but the owner can read the file, and no other file is left behind")
  void onlyOwnerCanRead() throws IOException {
    assumeTrue(folder.getFileSystem().supportedFileAttributeViews().contains("posix"));

    new PlayerKeyFile(folder.resolve("key")).loadOrCreate();

    assertThat(folder).isDirectoryContaining(file -> file.endsWith("key"));
    assertThat(folder.toFile().list()).containsExactly("key");
    assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(folder.resolve("key"))))
        .isEqualTo("rw-------");
  }

  @SuppressWarnings("unused")
  private static List<String> damagedContent() {
    final String publicKey = PlayerKeys.of(Ed25519.generateKeyPair()).publicKey();
    return List.of(
        "",
        "not JSON",
        "{}",
        "{\"publicKey\":\"?\",\"privateKey\":\"?\"}",
        "{\"publicKey\":\"" + publicKey + "\"}");
  }

  @ParameterizedTest
  @MethodSource("damagedContent")
  @DisplayName("A damaged file is replaced by a new key, which is then kept")
  void damagedFile(final String content) throws IOException {
    final Path file = folder.resolve("key");
    Files.writeString(file, content);

    final KeyPair created = new PlayerKeyFile(file).loadOrCreate();

    assertThat(publicKey(new PlayerKeyFile(file).loadOrCreate())).isEqualTo(publicKey(created));
  }

  @Test
  @DisplayName("A player can play even if the key can neither be read nor saved")
  void unusableFile() throws IOException {
    final Path file = folder.resolve("key");
    Files.createDirectories(file.resolve("a folder in place of the file"));

    assertThat(new PlayerKeyFile(file).loadOrCreate().getPrivate()).isNotNull();

    assertThat(folder.toFile().list()).containsExactly("key");
  }
}
