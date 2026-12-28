package org.triplea.map.description.file;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import lombok.Builder;
import org.triplea.io.FileUtils;

/**
 * Job that runs across all downloaded map folders and generates a 'map.yml' file for each map where
 * missing.
 */
@Builder
public class MapDescriptionYamlGeneratorRunner {

  /** Runs the generation while showing its progress, invoked only if there are many files. */
  private final Consumer<Runnable> progressIndicator;

  /** Path to where downloaded maps can be found. */
  private final Path downloadedMapsFolder;

  public void generateYamlFiles() {
    final Collection<Path> toGenerate =
        FileUtils.listFiles(downloadedMapsFolder).stream()
            .filter(Files::isDirectory)
            .filter(folder -> MapDescriptionYamlReader.findMapYmlFile(folder).isEmpty())
            .collect(Collectors.toList());
    final Runnable generateTask = () -> toGenerate.forEach(MapDescriptionYaml::generateForMap);
    if (toGenerate.size() > 4) {
      progressIndicator.accept(generateTask);
    } else {
      generateTask.run();
    }
  }
}
