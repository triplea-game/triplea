package games.strategy.engine.auto.update;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.framework.system.SystemProperties;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * The TripleA processes, besides this one, that this user runs from the same installation: each
 * game that is hosted or joined from the lobby has its own, and so has a TripleA that was started a
 * second time. Such a process ends when its window is closed or when it crashes; until then it uses
 * the files that an update replaces. The installer of an update counts as well.
 */
@UtilityClass
class OtherTripleAProcesses {
  static boolean isAnyRunning() {
    // Hosted and joined games run with the installation's Java, and on Linux everything does. On
    // Windows and macOS the launcher is an executable of its own.
    final String java = Path.of(SystemProperties.getJavaHome(), "bin").toString();
    final String launcher = ProcessHandle.current().info().command().orElse(java);
    return isInstallerRunning()
        || ProcessHandle.allProcesses()
            .filter(process -> !process.equals(ProcessHandle.current()))
            .flatMap(process -> process.info().command().stream())
            .anyMatch(
                command ->
                    Stream.of(java, launcher)
                        .anyMatch(
                            start -> command.regionMatches(true, 0, start, 0, start.length())));
  }

  static boolean isInstallerRunning() {
    return ProcessHandle.allProcesses()
        .map(ProcessHandle::info)
        .anyMatch(OtherTripleAProcesses::isInstaller);
  }

  @VisibleForTesting
  static boolean isInstaller(final ProcessHandle.Info process) {
    // An installer that hangs must not keep the player out forever.
    final Instant earliestStart = Instant.now().minus(Duration.ofMinutes(10));
    // On Linux, the installer is a script at first, which only the command line tells. Windows has
    // no command lines. Without a command, the process is that of another user.
    final String command = process.command().map(process.commandLine()::orElse).orElse("");
    return process.startInstant().filter(earliestStart::isBefore).isPresent()
        && ((command.contains(Path.of("install4j", "update").toString())
                && command.contains("TripleA_"))
            // what install4j calls the process that replaces the app on macOS
            || command.contains("singleBundleAutoUpdater"));
  }
}
