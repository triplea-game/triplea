package games.strategy.engine.history;

import games.strategy.engine.data.serializer.ObjectGraphDiff;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * Compares two histories node by node: titles, steps, everything that the nodes show, and which
 * changes belong to them. The changes themselves are left out, except for their number.
 */
@UtilityClass
public class HistoryDiff {
  /** Has every field of a node, as the content is what a Java save holds. */
  private record Node(int level, SerializationWriter content, int changeStart, int changeStop) {}

  /** Returns a line for each difference, up to a limit; empty if the histories are equal. */
  public static List<String> between(
      final History expected, final History actual, final String... ignoredFields) {
    return ObjectGraphDiff.between(
        List.of(getNodes(expected), expected.getNextNewChangeIndex()),
        List.of(getNodes(actual), actual.getNextNewChangeIndex()),
        Stream.concat(
                Stream.of(ignoredFields),
                Stream.of(
                    "GameData.gameHistory",
                    // null in old saves, and otherwise empty
                    "MoveDescription.unitsToSeaTransports",
                    "MoveDescription.airTransportsDependents"))
            .distinct()
            .toArray(String[]::new));
  }

  private static List<Node> getNodes(final History history) {
    return Collections.list(((HistoryNode) history.getRoot()).preorderEnumeration()).stream()
        .skip(1)
        .map(HistoryNode.class::cast)
        .map(
            node ->
                switch (node) {
                  case IndexedHistoryNode indexed ->
                      new Node(
                          node.getLevel(),
                          node.getWriter(),
                          indexed.getChangeStartIndex(),
                          indexed.getNextChangeIndexAfter());
                  case EventChild child ->
                      new Node(node.getLevel(), node.getWriter(), child.getChangeIndex(), -1);
                  default -> new Node(node.getLevel(), node.getWriter(), -1, -1);
                })
        .toList();
  }
}
