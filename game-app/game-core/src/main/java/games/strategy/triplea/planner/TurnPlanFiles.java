package games.strategy.triplea.planner;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import games.strategy.engine.data.Unit;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Keeps turn plans on this computer, one file per game. They are not in the save game, because in a
 * game by email or forum the opponents open the same save.
 *
 * <p>A game has no id of its own, but the ids of its units are unique and are kept in save games.
 * So a file is named after one unit of the game.
 */
@AllArgsConstructor
@Slf4j
public class TurnPlanFiles {
  private static final String EXTENSION = ".json";

  private final Path folder;

  /**
   * @param units All units of the game, including lost ones.
   * @return The plans by player name.
   */
  public Map<String, TurnPlan> load(final Collection<Unit> units) {
    try {
      final Optional<Path> file = findFile(units);
      if (file.isEmpty()) {
        return Map.of();
      }
      final Map<String, TurnPlan> plans =
          new Gson().fromJson(Files.readString(file.get()), new TypeToken<>() {});
      return plans == null ? Map.of() : Map.copyOf(plans);
    } catch (final IOException | RuntimeException e) {
      // Valid JSON can still lack a part of a plan, which Gson reports as any RuntimeException.
      log.warn("Failed to read the turn plans in " + folder, e);
      return Map.of();
    }
  }

  /**
   * Replaces the plans of the game.
   *
   * @param units All units of the game, including lost ones.
   */
  public void save(final Collection<Unit> units, final Map<String, TurnPlan> plans) {
    final Map<String, TurnPlan> plansToKeep =
        plans.entrySet().stream()
            .filter(plan -> !plan.getValue().isEmpty())
            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    try {
      final Optional<Path> existing = findFile(units);
      if (plansToKeep.isEmpty()) {
        if (existing.isPresent()) {
          Files.delete(existing.get());
        }
        return;
      }
      Files.createDirectories(folder);
      final Path file =
          existing.orElseGet(() -> folder.resolve(units.iterator().next().getId() + EXTENSION));
      Files.writeString(file, new Gson().toJson(plansToKeep));
    } catch (final IOException e) {
      log.warn("Failed to save the turn plans in " + folder, e);
    }
  }

  private Optional<Path> findFile(final Collection<Unit> units) throws IOException {
    if (!Files.isDirectory(folder)) {
      return Optional.empty();
    }
    final var fileNames =
        units.stream()
            .map(Unit::getId)
            .map(UUID::toString)
            .map(id -> id + EXTENSION)
            .collect(Collectors.toSet());
    try (Stream<Path> files = Files.list(folder)) {
      return files.filter(file -> fileNames.contains(file.getFileName().toString())).findFirst();
    }
  }
}
