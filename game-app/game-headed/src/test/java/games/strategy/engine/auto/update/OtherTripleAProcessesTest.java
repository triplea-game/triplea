package games.strategy.engine.auto.update;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

final class OtherTripleAProcessesTest {
  /** An installer unpacks its own Java next to the download. Here, that is a copy of 'sleep'. */
  @Test
  @EnabledOnOs(OS.LINUX)
  void noticesAnInstallerUntilItIsKilled(@TempDir final Path cache) throws Exception {
    final Path installer = cache.resolve("install4j/update/id/TripleA_1_unix.sh.1.dir/sleep");
    Files.createDirectories(installer.getParent());
    Files.copy(Path.of("/bin/sleep").toRealPath(), installer);

    assertThat(installer.toFile().setExecutable(true)).isTrue();
    final Process process = new ProcessBuilder(installer.toString(), "60").start();

    assertThat(OtherTripleAProcesses.isInstaller(process.info())).isTrue();
    process.destroyForcibly().waitFor();
    assertThat(OtherTripleAProcesses.isInstaller(process.info())).isFalse();
  }
}
