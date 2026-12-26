package games.strategy.engine.data;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.ObjectGraphDiff;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.history.History;
import games.strategy.engine.history.HistoryDiff;
import games.strategy.engine.history.HistoryNode;
import games.strategy.engine.history.HistoryRecords;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.stream.StreamSupport;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Writes the history of real saves as text, and adds it record by record to the game as it was at
 * its start. The two histories must be equal node by node, and so must the games when both are
 * taken back to the same node, as the history view does.
 */
class HistoryRecordsSaveTest {
  private static final int VIEWED_NODES = 10;

  @ParameterizedTest
  @MethodSource
  void historyReadFromTextIsTheSame(final Path save) throws Exception {
    final GameData original = GameDataManager.loadGame(save).orElseThrow();
    final List<String> text = writeHistory(original);
    final GameData copy = GameDataManager.loadGame(save).orElseThrow();
    GameRewinder.undoAll(copy);
    GameRewinder.forgetUnitsNotInPlay(copy);
    copy.setHistory(new History(copy));

    final HistoryRecords records = new HistoryRecords(new GameRefResolver(copy));
    text.forEach(line -> records.add(JsonParser.parseString(line).getAsJsonObject()));

    assertThat(writeHistory(copy)).isEqualTo(text);
    // Undoing changes the order of the units in a territory, so do it to the original too.
    GameRewinder.undoAll(original);
    GameRewinder.getChanges(original).forEach(original::performChange);
    final List<HistoryNode> nodes = getNodes(original);
    final List<HistoryNode> copiedNodes = getNodes(copy);
    original.getHistory().enableSeeking(null);
    copy.getHistory().enableSeeking(null);
    for (int i = VIEWED_NODES; i >= 0; i--) {
      final int viewed = (nodes.size() - 1) * i / VIEWED_NODES;
      original.getHistory().gotoNode(nodes.get(viewed));
      copy.getHistory().gotoNode(copiedNodes.get(viewed));
      assertSame(original, copy, "at node " + viewed + ": " + nodes.get(viewed));
    }
  }

  @SuppressWarnings("unused")
  static Collection<Path> historyReadFromTextIsTheSame() throws IOException {
    // the game of an older release is never saved as text
    return TestDataFileLister.listFilesInTestClasspathDir("save-games").stream()
        .filter(save -> save.getFileName().toString().startsWith("2026-12"))
        .toList();
  }

  private static List<String> writeHistory(final GameData data) {
    return StreamSupport.stream(
            new HistoryRecords(new GameRefResolver(data)).writeAll().spliterator(), false)
        .map(JsonObject::toString)
        .toList();
  }

  private static List<HistoryNode> getNodes(final GameData data) {
    return Collections.list(((HistoryNode) data.getHistory().getRoot()).preorderEnumeration())
        .stream()
        .map(HistoryNode.class::cast)
        .toList();
  }

  private static void assertSame(
      final GameData original, final GameData copy, final String description) {
    final String[] ignoredFields = {
      // compared node by node
      "GameData.gameHistory",
      // has units that were never in play, eg: those of a change that was undone
      "GameData.unitsList",
      // a save also holds the step that comes next
      "GameSequence.currentIndex",
      // the original performs its changes again in its last round
      "Relationship.roundCreated"
    };
    assertThat(HistoryDiff.between(original.getHistory(), copy.getHistory(), ignoredFields))
        .as(description)
        .isEmpty();
    assertThat(ObjectGraphDiff.between(original, copy, ignoredFields)).as(description).isEmpty();
  }
}
