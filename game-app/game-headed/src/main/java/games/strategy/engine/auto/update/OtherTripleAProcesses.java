package games.strategy.engine.auto.update;

import games.strategy.engine.framework.system.SystemProperties;
import java.nio.file.Path;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * The TripleA processes, besides this one, that this user runs from the same installation: each
 * game that is hosted or joined from the lobby has its own, and so has a TripleA that was started a
 * second time. Such a process ends when its window is closed or when it crashes; until then it uses
 * the files that an update replaces.
 */
@UtilityClass
class OtherTripleAProcesses {
  static boolean isAnyRunning() {
    // Hosted and joined games run with the installation's Java, and on Linux everything does. On
    // Windows and macOS the launcher is an executable of its own.
    final String java = Path.of(SystemProperties.getJavaHome(), "bin").toString();
    final String launcher = ProcessHandle.current().info().command().orElse(java);
    return ProcessHandle.allProcesses()
        .filter(process -> !process.equals(ProcessHandle.current()))
        .flatMap(process -> process.info().command().stream())
        .anyMatch(
            command ->
                Stream.of(java, launcher)
                    .anyMatch(start -> command.regionMatches(true, 0, start, 0, start.length())));
  }
}
