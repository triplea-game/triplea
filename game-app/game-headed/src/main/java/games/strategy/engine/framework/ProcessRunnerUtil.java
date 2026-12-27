package games.strategy.engine.framework;

import games.strategy.engine.ClientFileSystemHelper;
import games.strategy.engine.framework.system.SystemProperties;
import java.io.IOException;
import java.io.Writer;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NonNls;

/** To hold various static utility methods for running a java program. */
@Slf4j
@UtilityClass
class ProcessRunnerUtil {

  public static List<String> createBasicJavaArgs() {
    @NonNls List<String> commands = new ArrayList<>();

    String javaCommand = Path.of(SystemProperties.getJavaHome(), "bin", "java").toString();
    commands.add(javaCommand);
    commands.add("-classpath");
    commands.add(SystemProperties.getJavaClassPath());

    Optional<String> maxMemory =
        ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
            .filter(s -> s.toLowerCase(Locale.ROOT).startsWith("-xmx"))
            .map(s -> s.substring(4))
            .findFirst();
    maxMemory.ifPresent(max -> commands.add("-Xmx" + max));
    // all of them: the last one counts, and a player's own comes after the launcher's
    ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
        .filter(s -> s.toLowerCase(Locale.ROOT).startsWith("-xss"))
        .forEach(commands::add);
    if (SystemProperties.isMac()) {
      commands.add("-Dapple.laf.useScreenMenuBar=true");
      commands.add("-Xdock:name=\"TripleA\"");
      // pinch-to-zoom needs this, see: org.triplea.swing.gestures.Gestures
      commands.add("--add-opens=java.desktop/com.apple.eawt.event=ALL-UNNAMED");
      final Path icons = ClientFileSystemHelper.getRootFolder().resolve("icons/triplea_icon.png");
      if (Files.exists(icons)) {
        commands.add("-Xdock:icon=" + icons.toAbsolutePath());
      }
    }
    return commands;
  }

  /**
   * Starts a process that can read the text on its standard input, and nothing after it. For what
   * other users of the computer must not see, as they can the command.
   *
   * @return Empty if the process did not start.
   */
  static Optional<Process> exec(final List<String> commands, final String standardInput) {
    try {
      final Process process =
          new ProcessBuilder(commands)
              .redirectOutput(ProcessBuilder.Redirect.INHERIT)
              .redirectError(ProcessBuilder.Redirect.INHERIT)
              .start();
      try (Writer writer = process.outputWriter(StandardCharsets.UTF_8)) {
        writer.write(standardInput);
      }
      return Optional.of(process);
    } catch (final IOException e) {
      log.error("Failed to start new process", e);
      return Optional.empty();
    }
  }

  static void exec(final List<String> commands) {
    try {
      new ProcessBuilder(commands).inheritIO().start();
    } catch (final IOException e) {
      log.error("Failed to start new process", e);
    }
  }
}
