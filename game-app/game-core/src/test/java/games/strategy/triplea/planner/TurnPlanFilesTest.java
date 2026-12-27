package games.strategy.triplea.planner;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TurnPlanFilesTest {
  private static final TurnPlan PLAN =
      TurnPlan.EMPTY.withMove(
          Set.of(UUID.randomUUID(), UUID.randomUUID()), List.of("Berlin", "Poland", "Russia"));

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

  @ParameterizedTest
  @ValueSource(
      strings = {"", "{\"British\":", "{\"British\":null}", "{\"British\":{\"moves\":[{}]}}"})
  void aDamagedFileCountsAsNoPlan(final String content) throws IOException {
    final TurnPlanFiles files = new TurnPlanFiles(tempDir);
    final Collection<Unit> units = unitsOfNewGame();
    Files.writeString(tempDir.resolve(units.iterator().next().getId() + ".json"), content);

    assertThat(files.load(units)).isEmpty();
  }
}
