package games.strategy.triplea.planner;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TurnPlanFilesTest {
  private static final TurnPlan PLAN =
      TurnPlan.EMPTY
          .withMove(
              Set.of(UUID.randomUUID(), UUID.randomUUID()), List.of("Berlin", "Poland", "Russia"))
          .withPurchase(Map.of("buyInfantry", 3));

  @TempDir private Path tempDir;

  private static Collection<Unit> unitsOfNewGame() {
    final GameData gameData = TestMapGameData.DELEGATE_TEST.getGameData();
    return gameData.getUnits().getUnits();
  }

  @Test
  void savedPlansComeBackForTheSameGameOnly() {
    final TurnPlanFiles files = new TurnPlanFiles(tempDir.resolve("plans"));
    final Collection<Unit> units = unitsOfNewGame();

    files.save(units, Map.of("British", PLAN, "Germans", TurnPlan.EMPTY));

    assertThat(files.load(units)).isEqualTo(Map.of("British", PLAN));
    assertThat(files.load(unitsOfNewGame())).isEmpty();
  }

  @Test
  void savingAgainReplacesThePlanAndAnEmptyPlanLeavesNoFile() {
    final TurnPlanFiles files = new TurnPlanFiles(tempDir);
    final Collection<Unit> units = unitsOfNewGame();

    files.save(units, Map.of("British", PLAN));
    files.save(units, Map.of("Germans", PLAN));
    assertThat(files.load(units)).isEqualTo(Map.of("Germans", PLAN));

    files.save(units, Map.of("Germans", TurnPlan.EMPTY));
    assertThat(tempDir).isEmptyDirectory();
  }

  /** An earlier save lacks the unit that the first file is named after, and gets another file. */
  @Test
  void theLatestPlanOfTheGameCounts() throws IOException {
    final TurnPlanFiles files = new TurnPlanFiles(tempDir);
    final List<Unit> units = List.copyOf(unitsOfNewGame());
    files.save(units, Map.of("British", PLAN));
    try (Stream<Path> saved = Files.list(tempDir)) {
      Files.setLastModifiedTime(saved.findAny().orElseThrow(), FileTime.fromMillis(0));
    }
    final List<Unit> unitsOfEarlierSave = units.subList(1, units.size());

    files.save(unitsOfEarlierSave, Map.of("Germans", PLAN));

    assertThat(files.load(units)).isEqualTo(Map.of("Germans", PLAN));
    files.save(units, Map.of());
    assertThat(tempDir).isEmptyDirectory();
  }

  @Test
  void aFileWithoutPurchasesLoads() throws IOException {
    final TurnPlanFiles files = new TurnPlanFiles(tempDir);
    final Collection<Unit> units = unitsOfNewGame();
    final UUID id = UUID.randomUUID();
    Files.writeString(
        tempDir.resolve(units.iterator().next().getId() + ".json"),
        String.format(
            "{\"British\":{\"moves\":[{\"id\":\"%1$s\",\"units\":[\"%1$s\"],\"route\":[\"Kenya\",\"Egypt\"]}]}}",
            id));

    assertThat(files.load(units))
        .isEqualTo(
            Map.of(
                "British",
                new TurnPlan(
                    List.of(new PlannedMove(id, Set.of(id), List.of("Kenya", "Egypt"))),
                    Map.of())));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "{\"British\":",
        "{\"British\":null}",
        "{\"British\":{\"moves\":[{}]}}",
        "{\"British\":{\"purchase\":{\"buyInfantry\":null}}}"
      })
  void aDamagedFileCountsAsNoPlan(final String content) throws IOException {
    final TurnPlanFiles files = new TurnPlanFiles(tempDir);
    final Collection<Unit> units = unitsOfNewGame();
    Files.writeString(tempDir.resolve(units.iterator().next().getId() + ".json"), content);

    assertThat(files.load(units)).isEmpty();
  }
}
