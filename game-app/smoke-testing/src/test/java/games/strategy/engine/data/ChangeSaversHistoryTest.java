package games.strategy.engine.data;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.JsonParser;
import games.strategy.engine.data.changefactory.ChangeSavers;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.ObjectGraphDiff;
import games.strategy.engine.framework.GameDataManager;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Plays the history of real saves twice, side by side: one game performs the changes as they are,
 * the other performs what is read from their JSON. After every change, forwards and then backwards,
 * the games must be equal field by field.
 *
 * <p>As in a save, all changes are written at the end of the game, when units can have another
 * owner than at the time of the change.
 */
class ChangeSaversHistoryTest {

  @ParameterizedTest
  @MethodSource
  void changesReadFromJsonHaveTheSameEffect(final Path save) throws Exception {
    final GameData original = GameDataManager.loadGame(save).orElseThrow();
    final GameData copy = GameDataManager.loadGame(save).orElseThrow();
    final List<Change> changes = GameRewinder.getChanges(original);
    final GameRefResolver originalRefs = new GameRefResolver(original);
    final List<String> changesAsJson =
        changes.stream()
            .map(change -> ChangeSavers.write(change, originalRefs).toString())
            .toList();
    GameRewinder.undoAll(original);
    GameRewinder.undoAll(copy);
    // The other side of a network game doesn't know a unit before the change that adds it.
    GameRewinder.forgetUnitsNotInPlay(copy);
    final GameRefResolver copyRefs = new GameRefResolver(copy);
    assertSameState(copy, original, "before the first change");

    for (int i = 0; i < changes.size(); i++) {
      final String json = changesAsJson.get(i);
      original.performChange(changes.get(i));
      copy.performChange(
          ChangeSavers.read(JsonParser.parseString(json).getAsJsonObject(), copyRefs));
      assertSameState(copy, original, "after change " + i + ": " + json);
    }

    for (int i = changes.size() - 1; i >= 0; i--) {
      final String json = changesAsJson.get(i);
      original.performChange(changes.get(i).invert());
      copy.performChange(
          ChangeSavers.read(JsonParser.parseString(json).getAsJsonObject(), copyRefs).invert());
      assertSameState(copy, original, "after undoing change " + i + ": " + json);
    }
  }

  @SuppressWarnings("unused")
  static Collection<Path> changesReadFromJsonHaveTheSameEffect() throws IOException {
    // the changes of older releases are replaced first, see HistoryRecordsSaveTest
    return TestDataFileLister.listFilesInTestClasspathDir("save-games").stream()
        .filter(save -> save.getFileName().toString().startsWith("2026-12"))
        .toList();
  }

  private static void assertSameState(
      final GameData actual, final GameData expected, final String when) {
    final List<String> differences =
        ObjectGraphDiff.between(
            expected,
            actual,
            // holds the changes themselves
            "GameData.gameHistory",
            // has units before they are in play, see GameRewinder
            "GameData.unitsList");
    assertThat(differences).as(when).isEmpty();
  }
}
